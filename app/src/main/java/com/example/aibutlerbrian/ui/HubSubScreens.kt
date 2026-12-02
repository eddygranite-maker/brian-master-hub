package com.example.aibutlerbrian.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.androidtv.AndroidTvKey
import com.example.aibutlerbrian.androidtv.AndroidTvState
import kotlinx.coroutines.launch
import java.time.LocalDate

// ---- Shared Sub-Screen Shell ----

@Composable
internal fun SubScreenScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("← Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun OptionCard(
    badge: String,
    title: String,
    subtitle: String,
    accentColor: Color = MaterialTheme.colorScheme.primaryContainer,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badge,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "›",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

// ---- 1. Entertainment ----

@Composable
internal fun EntertainmentScreen(
    onOpenTv: () -> Unit,
    onOpenStreaming: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenWatchlist: () -> Unit,
    onOpenLighting: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SubScreenScaffold(
        title = "Entertainment",
        subtitle = "TV, streaming, music, watchlist & lighting",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            OptionCard(
                badge = "📺",
                title = "TV",
                subtitle = "Compact Wi-Fi Android TV remote",
                onClick = onOpenTv
            )
        }
        item {
            OptionCard(
                badge = "▶",
                title = "Streaming",
                subtitle = "Launch Netflix, YouTube, Disney+ & more on TV",
                onClick = onOpenStreaming
            )
        }
        item {
            OptionCard(
                badge = "♫",
                title = "Music",
                subtitle = "YouTube & YouTube Music on TCL TV",
                onClick = onOpenMusic
            )
        }
        item {
            OptionCard(
                badge = "★",
                title = "Watchlist",
                subtitle = "Saved shows and films to watch",
                onClick = onOpenWatchlist
            )
        }
        item {
            OptionCard(
                badge = "☀",
                title = "Lighting",
                subtitle = "Phase 2 smart bulb controls",
                onClick = onOpenLighting
            )
        }
    }
}

private data class TvStreamingApp(
    val badge: String,
    val label: String,
    val uri: String,
    val accent: Color
)

private val tvStreamingApps = listOf(
    TvStreamingApp("N", "Netflix", "https://www.netflix.com/", Color(0xFF8E1B1B)),
    TvStreamingApp("▶", "YouTube", "https://www.youtube.com", Color(0xFFA31D1D)),
    TvStreamingApp("P+", "Paramount+", "https://www.paramountplus.com/", Color(0xFF19457A)),
    TvStreamingApp("P", "Prime Video", "https://www.primevideo.com/", Color(0xFF1A5E7A)),
    TvStreamingApp("D+", "Disney+", "https://www.disneyplus.com/", Color(0xFF1B3A70)),
    TvStreamingApp("ITV", "ITVX", "https://www.itv.com/", Color(0xFF2E5C3B)),
    TvStreamingApp("BBC", "BBC iPlayer", "https://www.bbc.co.uk/iplayer", Color(0xFF8C2152))
)

@Composable
private fun TvConnectionStatusBanner(
    onOpenTvRemote: () -> Unit,
    statusText: String
) {
    val context = LocalContext.current
    val remote = remember { TvRemoteManager.activeRemoteOrDefault(context) }
    val state by (remote?.state?.collectAsState()
        ?: remember { mutableStateOf<AndroidTvState>(AndroidTvState.Idle) })
    val host = remote?.device?.host ?: DEFAULT_LIVING_ROOM_IP

    val dotColor = when (state) {
        is AndroidTvState.Active -> Color(0xFF4CAF50)
        is AndroidTvState.Connecting,
        is AndroidTvState.Reconnecting -> Color(0xFFFFB74D)
        is AndroidTvState.Error,
        is AndroidTvState.Idle -> Color(0xFFE24C4B)
    }
    val stateLabel = when (val st = state) {
        is AndroidTvState.Active -> "Connected to $host"
        is AndroidTvState.Connecting -> "Connecting to $host…"
        is AndroidTvState.Reconnecting -> "Reconnecting to $host (${st.attempt})…"
        is AndroidTvState.Error -> "TV error: ${st.message}"
        is AndroidTvState.Idle -> if (remote?.isPaired == true) {
            "Ready — will auto-connect to $host"
        } else {
            "Not paired with $host yet"
        }
    }

    SectionCard(title = "TCL TV status") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = stateLabel,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            TextButton(onClick = onOpenTvRemote) {
                Text("Remote")
            }
        }
        if (statusText.isNotBlank()) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun StreamingTvScreen(
    onOpenTvRemote: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var statusText by remember {
        mutableStateOf("Tap any app below to launch it directly on your TCL TV.")
    }

    SubScreenScaffold(
        title = "Streaming",
        subtitle = "Launch apps directly on your TCL TV",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            TvConnectionStatusBanner(
                onOpenTvRemote = onOpenTvRemote,
                statusText = statusText
            )
        }

        items(tvStreamingApps.size) { index ->
            val app = tvStreamingApps[index]
            OptionCard(
                badge = app.badge,
                title = app.label,
                subtitle = "Launch ${app.label} on TV",
                accentColor = app.accent,
                onClick = {
                    scope.launch {
                        statusText = "Launching ${app.label} on TV…"
                        val result = TvRemoteManager.launchOnTv(context, app.uri, app.label)
                        statusText = result.getOrElse { it.message ?: "Could not launch ${app.label}." }
                        result.onFailure {
                            Toast.makeText(context, statusText, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            )
        }
    }
}

@Composable
internal fun MusicControlScreen(
    onOpenTvRemote: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var statusText by remember {
        mutableStateOf("Launches on your TCL TV (auto-connects to $DEFAULT_LIVING_ROOM_IP if needed).")
    }

    fun launchMusicAppOnTv(uri: String, label: String) {
        scope.launch {
            statusText = "Launching $label on TCL TV…"
            val result = TvRemoteManager.launchOnTv(context, uri, label)
            statusText = result.getOrElse { it.message ?: "Could not launch $label on TV." }
            result.onFailure {
                Toast.makeText(context, statusText, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun sendTvMediaKey(key: AndroidTvKey, label: String) {
        scope.launch {
            val result = TvRemoteManager.sendKeyOnTv(context, key, label)
            statusText = result.getOrElse { it.message ?: "TV not connected." }
            result.onFailure {
                Toast.makeText(context, statusText, Toast.LENGTH_SHORT).show()
            }
        }
    }

    SubScreenScaffold(
        title = "Music",
        subtitle = "YouTube & YouTube Music on TCL TV",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            TvConnectionStatusBanner(
                onOpenTvRemote = onOpenTvRemote,
                statusText = statusText
            )
        }

        item {
            OptionCard(
                badge = "▶",
                title = "YouTube",
                subtitle = "Launch YouTube on TCL TV (https://www.youtube.com)",
                accentColor = Color(0xFFA31D1D),
                onClick = { launchMusicAppOnTv("https://www.youtube.com", "YouTube") }
            )
        }

        item {
            OptionCard(
                badge = "♫",
                title = "YouTube Music",
                subtitle = "Launch YouTube Music on TCL TV (https://music.youtube.com)",
                accentColor = Color(0xFF8C1D40),
                onClick = { launchMusicAppOnTv("https://music.youtube.com", "YouTube Music") }
            )
        }

        item {
            SectionCard(title = "TV playback controls") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { sendTvMediaKey(AndroidTvKey.MediaPrevious, "Previous") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("⏮ Prev")
                    }
                    Button(
                        onClick = { sendTvMediaKey(AndroidTvKey.MediaPlayPause, "Play / Pause") },
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("⏯ Play")
                    }
                    OutlinedButton(
                        onClick = { sendTvMediaKey(AndroidTvKey.MediaNext, "Next") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Next ⏭")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { sendTvMediaKey(AndroidTvKey.VolumeDown, "Volume Down") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Vol −")
                    }
                    OutlinedButton(
                        onClick = { sendTvMediaKey(AndroidTvKey.Mute, "Mute") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Mute")
                    }
                    OutlinedButton(
                        onClick = { sendTvMediaKey(AndroidTvKey.VolumeUp, "Volume Up") },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Vol +")
                    }
                }
            }
        }
    }
}

@Composable
internal fun LightingPlaceholderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SubScreenScaffold(
        title = "Lighting",
        subtitle = "Smart bulb controls",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            SectionCard(title = "Phase 2 — Smart Bulbs") {
                Text(
                    text = "This space is ready for direct smart bulb controls in Phase 2.",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = "Planned controls: Living Room & Bedroom toggles, brightness dimming, warm/cool scenes, and voice triggers via Brian.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Status: Waiting for Phase 2 bulb integration",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

// ---- 2. Schedule ----

@Composable
internal fun ScheduleScreen(
    onOpenTodoToday: () -> Unit,
    onOpenTodoWeek: () -> Unit,
    onOpenAppointments: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SubScreenScaffold(
        title = "Schedule",
        subtitle = "Tasks & upcoming appointments",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            OptionCard(
                badge = "✓",
                title = "To-Do Today",
                subtitle = "Today's saved checklist",
                onClick = onOpenTodoToday
            )
        }
        item {
            OptionCard(
                badge = "▤",
                title = "To-Do This Week",
                subtitle = "Weekly saved checklist",
                onClick = onOpenTodoWeek
            )
        }
        item {
            OptionCard(
                badge = "◷",
                title = "Appointments",
                subtitle = "Saved appointments & calendar",
                onClick = onOpenAppointments
            )
        }
    }
}

@Composable
internal fun AppointmentsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val savedAppointments = remember {
        mutableStateListOf<SavedAppointment>().apply {
            addAll(loadSavedAppointments(context))
        }
    }
    var titleDraft by rememberSaveable { mutableStateOf("") }
    var whenDraft by rememberSaveable { mutableStateOf("") }

    var hasCalendarPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var calendarRefreshToken by remember { mutableIntStateOf(0) }
    val calendarEvents = remember(hasCalendarPermission, calendarRefreshToken) {
        if (hasCalendarPermission) loadUpcomingAppointments(context) else emptyList()
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCalendarPermission = granted
        if (granted) calendarRefreshToken++
    }

    SubScreenScaffold(
        title = "Appointments",
        subtitle = "Saved list & phone calendar",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            SectionCard(title = "Add appointment") {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Appointment") },
                    placeholder = { Text("e.g. Dentist, GP, MOT") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = whenDraft,
                    onValueChange = { whenDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Date & time") },
                    placeholder = { Text("e.g. Thu 14 May at 10:30") },
                    singleLine = true
                )
                Button(
                    onClick = {
                        val cleanTitle = titleDraft.trim()
                        if (cleanTitle.isNotEmpty()) {
                            savedAppointments.add(
                                SavedAppointment(
                                    id = System.nanoTime(),
                                    title = cleanTitle,
                                    whenText = whenDraft.trim()
                                )
                            )
                            saveSavedAppointments(context, savedAppointments)
                            titleDraft = ""
                            whenDraft = ""
                        }
                    },
                    enabled = titleDraft.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save appointment")
                }
            }
        }

        item {
            SectionCard(title = "Saved appointments") {
                if (savedAppointments.isEmpty()) {
                    Text(
                        text = "No saved appointments yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    savedAppointments.forEachIndexed { index, appt ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = appt.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                if (appt.whenText.isNotBlank()) {
                                    Text(
                                        text = appt.whenText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    savedAppointments.removeAt(index)
                                    saveSavedAppointments(context, savedAppointments)
                                }
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Phone calendar (next 30 days)") {
                if (!hasCalendarPermission) {
                    Text(
                        text = "Allow calendar access to view your phone appointments here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = { permissionLauncher.launch(Manifest.permission.READ_CALENDAR) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Connect Calendar")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { calendarRefreshToken++ }) {
                            Text("Refresh")
                        }
                    }
                    if (calendarEvents.isEmpty()) {
                        Text(
                            text = "No upcoming calendar appointments in the next 30 days.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        calendarEvents.forEach { appt ->
                            OutlinedButton(
                                onClick = { openCalendarAppointment(context, appt.eventId) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.Start
                                ) {
                                    Text(
                                        text = appt.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = formatAppointmentTime(appt),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

// ---- 3. Comms ----

private data class CommsApp(
    val badge: String,
    val label: String,
    val packageName: String,
    val subtitle: String
)

private val commsApps = listOf(
    CommsApp("✉", "Gmail", "com.google.android.gm", "Personal & Google mail"),
    CommsApp("Z", "Zoho Mail", "com.zoho.mail", "Business inbox"),
    CommsApp("W", "WhatsApp", "com.whatsapp", "Personal messages & calls"),
    CommsApp("WB", "WhatsApp Business", "com.whatsapp.w4b", "Business messages"),
    CommsApp("✈", "Telegram", "org.telegram.messenger", "Telegram chats")
)

@Composable
internal fun CommsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    SubScreenScaffold(
        title = "Comms",
        subtitle = "Direct messaging & email launchers",
        onBack = onBack,
        modifier = modifier
    ) {
        items(commsApps.size) { index ->
            val app = commsApps[index]
            OptionCard(
                badge = app.badge,
                title = app.label,
                subtitle = app.subtitle,
                onClick = {
                    launchAppByPackage(
                        context = context,
                        packageName = app.packageName,
                        label = app.label
                    )
                }
            )
        }
    }
}

// ---- 4. Apps ----

@Composable
internal fun AppsHubScreen(
    onOpenPlants: () -> Unit,
    onOpenMeds: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenMenu: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SubScreenScaffold(
        title = "Apps",
        subtitle = "Personal trackers & notes",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SubGridCard(
                    badge = "❀",
                    title = "Plants",
                    subtitle = "Watering & care",
                    onClick = onOpenPlants,
                    modifier = Modifier.weight(1f)
                )
                SubGridCard(
                    badge = "✚",
                    title = "Meds",
                    subtitle = "Schedule & notes",
                    onClick = onOpenMeds,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SubGridCard(
                    badge = "☾",
                    title = "Sleep",
                    subtitle = "Log & routine",
                    onClick = onOpenSleep,
                    modifier = Modifier.weight(1f)
                )
                SubGridCard(
                    badge = "♨",
                    title = "Menu",
                    subtitle = "Meals & recipes",
                    onClick = onOpenMenu,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SubGridCard(
    badge: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier.height(148.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badge,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---- 5. Shopping ----

@Composable
internal fun ShoppingScreen(
    onOpenFoodShop: () -> Unit,
    onOpenGeneralShop: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    SubScreenScaffold(
        title = "Shopping",
        subtitle = "Saved lists & Amazon",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            OptionCard(
                badge = "🧺",
                title = "Food Shop List",
                subtitle = "Groceries & weekly food items",
                onClick = onOpenFoodShop
            )
        }
        item {
            OptionCard(
                badge = "🛍",
                title = "General Shop List",
                subtitle = "Household & general items",
                onClick = onOpenGeneralShop
            )
        }
        item {
            OptionCard(
                badge = "a",
                title = "Amazon",
                subtitle = "Open Amazon app or amazon.co.uk",
                accentColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                onClick = {
                    launchAppByPackage(
                        context = context,
                        packageName = "com.amazon.mShop.android.shopping",
                        label = "Amazon",
                        fallbackUrl = "https://www.amazon.co.uk"
                    )
                }
            )
        }
    }
}

// ---- 6. Work ----

internal val defaultWebsiteLinks = listOf(
    SavedLink(id = 1L, label = "Vercel", url = "https://vercel.com/dashboard"),
    SavedLink(id = 2L, label = "Make", url = "https://www.make.com/"),
    SavedLink(id = 3L, label = "ClickUp", url = "https://app.clickup.com/"),
    SavedLink(id = 4L, label = "GitHub", url = "https://github.com/")
)

internal val defaultAgentLinks = listOf(
    SavedLink(id = 11L, label = "ChatGPT", url = "https://chatgpt.com/", packageName = "com.openai.chatgpt"),
    SavedLink(id = 12L, label = "Perplexity", url = "https://www.perplexity.ai/", packageName = "ai.perplexity.app.android"),
    SavedLink(id = 13L, label = "Manus", url = "https://manus.im/", packageName = "tech.butterfly.app"),
    SavedLink(id = 14L, label = "Gemini", url = "https://gemini.google.com/app", packageName = "com.google.android.apps.bard")
)

@Composable
internal fun WorkScreen(
    onOpenWebsites: () -> Unit,
    onOpenAgents: () -> Unit,
    onOpenAppsIWant: () -> Unit,
    onOpenNewIdeas: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SubScreenScaffold(
        title = "Work",
        subtitle = "Websites, agents, apps & ideas",
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            OptionCard(
                badge = "🌐",
                title = "Websites",
                subtitle = "Saved work links & dashboards",
                onClick = onOpenWebsites
            )
        }
        item {
            OptionCard(
                badge = "✦",
                title = "Agents",
                subtitle = "AI assistants & saved agent links",
                onClick = onOpenAgents
            )
        }
        item {
            OptionCard(
                badge = "⊞",
                title = "Apps I Want",
                subtitle = "Saved wishlist of apps & tools",
                onClick = onOpenAppsIWant
            )
        }
        item {
            OptionCard(
                badge = "💡",
                title = "New Ideas",
                subtitle = "Saved project ideas & notes",
                onClick = onOpenNewIdeas
            )
        }
    }
}

// ---- Reusable Saved Screens ----

@Composable
internal fun SavedChecklistScreen(
    title: String,
    subtitle: String,
    storageKey: String,
    refreshToken: Int = 0,
    itemPlaceholder: String = "Add an item",
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val items = remember(storageKey, refreshToken) {
        mutableStateListOf<ChecklistItem>().apply {
            addAll(loadChecklist(context, storageKey))
        }
    }
    var draft by rememberSaveable(storageKey) { mutableStateOf("") }

    SubScreenScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            SectionCard(title = "Add item") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        label = { Text(itemPlaceholder) },
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val clean = draft.trim()
                            if (clean.isNotEmpty()) {
                                items.add(
                                    ChecklistItem(
                                        id = System.nanoTime(),
                                        text = clean,
                                        isPartDone = false,
                                        isDone = false,
                                        dueDate = if (storageKey == "work_today") {
                                            LocalDate.now().toString()
                                        } else {
                                            null
                                        }
                                    )
                                )
                                saveChecklist(context, storageKey, items)
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text("Add")
                    }
                }
            }
        }

        item {
            SectionCard(title = "Saved items (${items.size})") {
                if (items.isEmpty()) {
                    Text(
                        text = "Nothing saved here yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = item.isDone,
                                onCheckedChange = { checked ->
                                    items[index] = item.copy(isDone = checked, isPartDone = false)
                                    saveChecklist(context, storageKey, items)
                                }
                            )
                            Text(
                                text = item.text,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                textDecoration = if (item.isDone) {
                                    TextDecoration.LineThrough
                                } else {
                                    TextDecoration.None
                                },
                                color = if (item.isDone) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            TextButton(
                                onClick = {
                                    items.removeAt(index)
                                    saveChecklist(context, storageKey, items)
                                }
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedNotesChecklistScreen(
    title: String,
    subtitle: String,
    checklistKey: String,
    noteKey: String,
    itemPlaceholder: String = "Add a checklist item",
    notePlaceholder: String = "Write notes here (auto-saved)…",
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val items = remember(checklistKey) {
        mutableStateListOf<ChecklistItem>().apply {
            addAll(loadChecklist(context, checklistKey))
        }
    }
    var draft by rememberSaveable(checklistKey) { mutableStateOf("") }
    var noteText by remember(noteKey) { mutableStateOf(loadNote(context, noteKey)) }

    SubScreenScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        modifier = modifier
    ) {
        item {
            SectionCard(title = "Notes") {
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { updated ->
                        noteText = updated
                        saveNote(context, noteKey, updated)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(notePlaceholder) },
                    minLines = 3,
                    maxLines = 8
                )
            }
        }

        item {
            SectionCard(title = "Checklist (${items.size})") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier.weight(1f),
                        label = { Text(itemPlaceholder) },
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val clean = draft.trim()
                            if (clean.isNotEmpty()) {
                                items.add(
                                    ChecklistItem(
                                        id = System.nanoTime(),
                                        text = clean
                                    )
                                )
                                saveChecklist(context, checklistKey, items)
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank(),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Text("Add")
                    }
                }

                if (items.isEmpty()) {
                    Text(
                        text = "No checklist items yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    items.forEachIndexed { index, item ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = item.isDone,
                                onCheckedChange = { checked ->
                                    items[index] = item.copy(isDone = checked)
                                    saveChecklist(context, checklistKey, items)
                                }
                            )
                            Text(
                                text = item.text,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                textDecoration = if (item.isDone) {
                                    TextDecoration.LineThrough
                                } else {
                                    TextDecoration.None
                                },
                                color = if (item.isDone) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            TextButton(
                                onClick = {
                                    items.removeAt(index)
                                    saveChecklist(context, checklistKey, items)
                                }
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SavedLinksScreen(
    title: String,
    subtitle: String,
    storageKey: String,
    defaultLinks: List<SavedLink> = emptyList(),
    nameLabel: String = "Name",
    urlLabel: String = "Link (optional)",
    requireUrl: Boolean = true,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val customLinks = remember(storageKey) {
        mutableStateListOf<SavedLink>().apply {
            addAll(loadSavedLinks(context, storageKey))
        }
    }
    var nameDraft by rememberSaveable(storageKey, "name") { mutableStateOf("") }
    var urlDraft by rememberSaveable(storageKey, "url") { mutableStateOf("") }

    SubScreenScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        modifier = modifier
    ) {
        if (defaultLinks.isNotEmpty()) {
            item {
                SectionCard(title = "Quick links") {
                    defaultLinks.chunked(2).forEach { rowLinks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowLinks.forEach { link ->
                                OutlinedButton(
                                    onClick = { openSavedLink(context, link) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                                ) {
                                    Text(
                                        text = link.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (rowLinks.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Saved items (${customLinks.size})") {
                if (customLinks.isEmpty()) {
                    Text(
                        text = "Nothing saved here yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    customLinks.forEachIndexed { index, link ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (link.url.isNotBlank()) {
                                OutlinedButton(
                                    onClick = { openSavedLink(context, link) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.Start
                                    ) {
                                        Text(
                                            text = link.label,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = link.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    text = link.label,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            TextButton(
                                onClick = {
                                    customLinks.removeAt(index)
                                    saveSavedLinks(context, storageKey, customLinks)
                                }
                            ) {
                                Text("Delete")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "Add new") {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(nameLabel) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(urlLabel) },
                    placeholder = { Text("example.com") },
                    singleLine = true
                )
                Button(
                    onClick = {
                        val cleanName = nameDraft.trim()
                        val cleanUrl = if (urlDraft.isNotBlank()) {
                            normaliseWebsiteAddress(urlDraft)
                        } else {
                            ""
                        }
                        if (cleanName.isNotEmpty() && (!requireUrl || cleanUrl.isNotEmpty())) {
                            customLinks.add(
                                SavedLink(
                                    id = System.nanoTime(),
                                    label = cleanName,
                                    url = cleanUrl
                                )
                            )
                            saveSavedLinks(context, storageKey, customLinks)
                            nameDraft = ""
                            urlDraft = ""
                        }
                    },
                    enabled = nameDraft.isNotBlank() && (!requireUrl || urlDraft.isNotBlank()),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save")
                }
            }
        }
    }
}
