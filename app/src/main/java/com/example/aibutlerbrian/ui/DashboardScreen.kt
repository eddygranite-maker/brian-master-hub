package com.example.aibutlerbrian.ui

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.app.AlarmManager
import android.os.Build
import android.net.Uri
import android.provider.CalendarContract
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import org.json.JSONArray
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private enum class DashboardArea {
    WORK,
    PERSONAL,
    ANALYTICS
}

private data class ChecklistItem(
    val id: Long,
    val text: String,
    val isPartDone: Boolean,
    val isDone: Boolean,
    val dueDate: String? = null
)

private data class ShortcutItem(
    val label: String,
    val url: String,
    val packageName: String? = null
)

private data class CalendarCommand(
    val title: String,
    val start: LocalDateTime
)

private data class CalendarAppointment(
    val eventId: Long,
    val title: String,
    val startMillis: Long,
    val allDay: Boolean,
    val location: String?
)

private data class ShoppingCommand(
    val items: List<String>,
    val storageKey: String,
    val listLabel: String
)

private val agentShortcuts = listOf(
    ShortcutItem("ChatGPT", "https://chatgpt.com/", "com.openai.chatgpt"),
    ShortcutItem("Perplexity", "https://www.perplexity.ai/", "ai.perplexity.app.android"),
    ShortcutItem("Manus", "https://manus.im/", "tech.butterfly.app"),
    ShortcutItem("Gemini", "https://gemini.google.com/app", "com.google.android.apps.bard")
)

private val websiteShortcuts = listOf(
    ShortcutItem("Vercel", "https://vercel.com/dashboard"),
    ShortcutItem("Make", "https://www.make.com/"),
    ShortcutItem("ClickUp", "https://app.clickup.com/"),
    ShortcutItem("GitHub", "https://github.com/")
)

private val communicationShortcuts = listOf(
    ShortcutItem("Gmail", "https://mail.google.com/", "com.google.android.gm"),
    ShortcutItem("WhatsApp", "https://wa.me/", "com.whatsapp"),
    ShortcutItem("WhatsApp Business", "https://wa.me/", "com.whatsapp.w4b"),
    ShortcutItem("Zoho Mail", "https://mail.zoho.com/", "com.zoho.mail"),
    ShortcutItem("Telegram", "https://t.me/", "org.telegram.messenger"),
    ShortcutItem("LINE", "https://line.me/", "jp.naver.line.android"),
    ShortcutItem(
        "Messenger (Personal)",
        "https://www.messenger.com/",
        "com.facebook.orca"
    ),
    ShortcutItem(
        "Business Messages",
        "https://business.facebook.com/latest/inbox/",
        "com.facebook.pages.app"
    )
)


private val moveItAnalyticsShortcuts = listOf(
    ShortcutItem("Live Website", "https://moveitpetersfield.co.uk/"),
    ShortcutItem("Google Analytics", "https://analytics.google.com/"),
    ShortcutItem(
        "Search Console",
        "https://search.google.com/search-console?resource_id=sc-domain%3Amoveitpetersfield.co.uk"
    ),
    ShortcutItem("Vercel Analytics", "https://vercel.com/dashboard"),
    ShortcutItem("Facebook Page", "https://www.facebook.com/MoveItPetersfield")
)

private val hddAnalyticsShortcuts = listOf(
    ShortcutItem("Live Website", "https://hampshiredigitaldesign.co.uk/"),
    ShortcutItem("Google Analytics", "https://analytics.google.com/"),
    ShortcutItem(
        "Search Console",
        "https://search.google.com/search-console?resource_id=sc-domain%3Ahampshiredigitaldesign.co.uk"
    ),
    ShortcutItem("Vercel Analytics", "https://vercel.com/dashboard")
)

private val googleHomeShortcuts = listOf(
    ShortcutItem(
        "Open Google Home",
        "https://home.google.com/",
        "com.google.android.apps.chromecast.app"
    )
)

private val musicShortcuts = listOf(
    ShortcutItem(
        "YouTube Music",
        "https://music.youtube.com/",
        "com.google.android.apps.youtube.music"
    ),
    ShortcutItem("Amazon Music", "https://music.amazon.co.uk/", "com.amazon.mp3"),
    ShortcutItem("Spotify", "https://open.spotify.com/", "com.spotify.music")
)

private val tvShortcuts = listOf(
    ShortcutItem("BBC iPlayer", "https://www.bbc.co.uk/iplayer", "bbc.iplayer.android"),
    ShortcutItem("ITVX", "https://www.itv.com/", "air.ITVMobilePlayer"),
    ShortcutItem("Channel 4", "https://www.channel4.com/", "com.channel4.ondemand"),
    ShortcutItem("5", "https://www.channel5.com/", "com.mobileiq.demand5"),
    ShortcutItem(
        "discovery+",
        "https://www.discoveryplus.com/",
        "com.discovery.discoveryplus.mobile"
    ),
    ShortcutItem("Netflix", "https://www.netflix.com/", "com.netflix.mediaclient"),
    ShortcutItem(
        "Prime Video",
        "https://www.primevideo.com/",
        "com.amazon.avod.thirdpartyclient"
    ),
    ShortcutItem("Google TV", "https://tv.google/", "com.google.android.videos"),
    ShortcutItem("HBO Max", "https://www.hbomax.com/", "com.wbd.stream"),
    ShortcutItem(
        "CuriosityStream",
        "https://curiositystream.com/",
        "com.curiosity.curiositystream"
    )
)

@Composable
fun DashboardScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var selectedArea by rememberSaveable { mutableStateOf(DashboardArea.WORK) }
    var voiceMessage by rememberSaveable {
        mutableStateOf("Try: Add a DWP meeting on 21st August at 11")
    }
    var pendingCalendarCommand by remember { mutableStateOf<CalendarCommand?>(null) }
    var checklistRefreshToken by remember { mutableStateOf(0) }
    var showTvRemote by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        MorningBriefingScheduler.ensureScheduled(context)
    }

    if (showTvRemote) {
        TvRemoteScreen(
            modifier = modifier,
            onBack = { showTvRemote = false }
        )
        return
    }

    fun addCalendarCommand(command: CalendarCommand) {
        voiceMessage = insertCalendarEvent(context, command)
        Toast.makeText(context, voiceMessage, Toast.LENGTH_LONG).show()
    }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val command = pendingCalendarCommand
        val allowed = permissions[Manifest.permission.READ_CALENDAR] == true &&
            permissions[Manifest.permission.WRITE_CALENDAR] == true

        if (allowed && command != null) {
            addCalendarCommand(command)
        } else {
            voiceMessage = "Calendar permission is needed before Brian can add appointments."
        }
        pendingCalendarCommand = null
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            voiceMessage = "I did not hear a command."
        } else {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()

            if (spoken == null) {
                voiceMessage = "I did not hear a command."
            } else {
                val shoppingCommand = parseShoppingCommand(spoken)

                if (shoppingCommand != null) {
                    val addedCount = addShoppingItems(context, shoppingCommand)
                    checklistRefreshToken += 1
                    selectedArea = DashboardArea.PERSONAL
                    voiceMessage = if (addedCount == 1) {
                        shoppingCommand.items.first() + " added to " +
                            shoppingCommand.listLabel + "."
                    } else {
                        addedCount.toString() + " items added to " +
                            shoppingCommand.listLabel + "."
                    }
                    Toast.makeText(context, voiceMessage, Toast.LENGTH_LONG).show()
                } else {
                    val calendarCommand = parseCalendarCommand(spoken)

                    if (calendarCommand == null) {
                        voiceMessage = "I heard: \"" + spoken +
                            "\". Try: Add peanuts to food shopping."
                    } else {
                        pendingCalendarCommand = calendarCommand
                        val hasCalendarPermission =
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.READ_CALENDAR
                            ) == PackageManager.PERMISSION_GRANTED &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.WRITE_CALENDAR
                                ) == PackageManager.PERMISSION_GRANTED

                        if (hasCalendarPermission) {
                            addCalendarCommand(calendarCommand)
                            pendingCalendarCommand = null
                        } else {
                            calendarPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.READ_CALENDAR,
                                    Manifest.permission.WRITE_CALENDAR
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "AI Brian",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when (selectedArea) {
                    DashboardArea.WORK -> "Your work dashboard"
                    DashboardArea.PERSONAL -> "Your personal dashboard"
                    DashboardArea.ANALYTICS -> "Move It and HDD analytics"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "What would you like Brian to do?")
                    }

                    try {
                        speechLauncher.launch(speechIntent)
                    } catch (_: Exception) {
                        voiceMessage = "Speech recognition is not available on this phone."
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Talk to Brian")
            }
            OutlinedButton(
                onClick = { context.startActivity(Intent(context, com.example.aibutlerbrian.voice.RealtimeVoiceActivity::class.java)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Live conversation with Brian")
            }
            Text(
                text = voiceMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            AreaSelector(
                selectedArea = selectedArea,
                onAreaSelected = { selectedArea = it }
            )
        }

        when (selectedArea) {
            DashboardArea.WORK -> {
                item { ChecklistPanel("Today at Work", "work_today") }
                item { ChecklistPanel("This Week at Work", "work_week") }
                item { ShortcutPanel("Agents", agentShortcuts) }
                item { WebsitePanel() }
                item { ShortcutPanel("Communications", communicationShortcuts) }
            }

            DashboardArea.PERSONAL -> {
                item { MorningBriefingPanel() }
                item {
                    ChecklistPanel(
                        title = "Personal Tasks",
                        storageKey = "personal_tasks",
                        showCalendarAppointments = true
                    )
                }
                item {
                    ChecklistPanel(
                        "Food Shopping",
                        "food_shopping",
                        checklistRefreshToken
                    )
                }
                item {
                    ChecklistPanel(
                        "General Shopping",
                        "general_shopping",
                        checklistRefreshToken
                    )
                }
                item { GoogleHomeAccessPanel() }
                item { ShortcutPanel("Google Home app", googleHomeShortcuts) }
                item { ShortcutPanel("Music", musicShortcuts) }
                item {
                    TvRemoteEntryPanel(
                        onOpenRemote = { showTvRemote = true }
                    )
                }
                item { ShortcutPanel("TV", tvShortcuts) }
            }

            DashboardArea.ANALYTICS -> {
                item {
                    ShortcutPanel(
                        "Move It Petersfield",
                        moveItAnalyticsShortcuts
                    )
                }
                item {
                    ShortcutPanel(
                        "Hampshire Digital Design",
                        hddAnalyticsShortcuts
                    )
                }
            }
        }
    }
}

@Composable
private fun MorningBriefingPanel() {
    val context = LocalContext.current
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasLocationPermission = granted
    }
    val alarmManager = remember {
        context.getSystemService(AlarmManager::class.java)
    }
    val canUseExactAlarm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        alarmManager.canScheduleExactAlarms()

    DashboardCard(title = "Morning briefing") {
        Text(
            text = "Every morning at 09:30. Brian will speak the date, time, " +
                "weather, today's tasks and anything still outstanding.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                MorningBriefingScheduler.triggerNow(context)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Play Briefing Now")
        }
        if (!hasLocationPermission) {
            OutlinedButton(
                onClick = {
                    locationPermissionLauncher.launch(
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Use My Location for Weather")
            }
            Text(
                text = "Until location is allowed, weather will use Petersfield.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!canUseExactAlarm) {
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    } catch (_: Exception) {
                        Toast.makeText(
                            context,
                            "Open Alarms & reminders in Brian's app settings.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Allow Precise 09:30 Timing")
            }
            Text(
                text = "Without this permission, Android can deliver the briefing later.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TvRemoteEntryPanel(onOpenRemote: () -> Unit) {
    DashboardCard(title = "Television remote") {
        Text(
            text = "One remote for the living-room Google TV and bedroom Hisense TV.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = onOpenRemote,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Open TV Remote")
        }
    }
}

@Composable
private fun GoogleHomeAccessPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by rememberSaveable {
        mutableStateOf("Link Brian once, then voice commands can control your Home devices directly.")
    }

    DashboardCard(title = "Google Home control") {
        Button(
            onClick = {
                scope.launch {
                    status = GoogleHomeController.requestAccess(context)
                    Toast.makeText(context, status, Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Link Google Home to Brian")
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AreaSelector(
    selectedArea: DashboardArea,
    onAreaSelected: (DashboardArea) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AreaButton(
            text = "Work",
            selected = selectedArea == DashboardArea.WORK,
            onClick = { onAreaSelected(DashboardArea.WORK) },
            modifier = Modifier.weight(1f)
        )
        AreaButton(
            text = "Personal",
            selected = selectedArea == DashboardArea.PERSONAL,
            onClick = { onAreaSelected(DashboardArea.PERSONAL) },
            modifier = Modifier.weight(1f)
        )
        AreaButton(
            text = "Analytics",
            selected = selectedArea == DashboardArea.ANALYTICS,
            onClick = { onAreaSelected(DashboardArea.ANALYTICS) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun AreaButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(text)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(text)
        }
    }
}

@Composable
private fun ChecklistPanel(
    title: String,
    storageKey: String,
    refreshToken: Int = 0,
    showCalendarAppointments: Boolean = false
) {
    val context = LocalContext.current
    val checklistItems = remember(storageKey, refreshToken) {
        mutableStateListOf<ChecklistItem>().apply {
            addAll(loadChecklist(context, storageKey))
        }
    }
    var draft by rememberSaveable(storageKey) { mutableStateOf("") }

    DashboardCard(title = title) {
        if (showCalendarAppointments) {
            CalendarAppointmentsSection()
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                label = { Text("Add an item") },
                singleLine = true
            )
            Button(
                onClick = {
                    val cleanText = draft.trim()
                    if (cleanText.isNotEmpty()) {
                        checklistItems.add(
                            ChecklistItem(
                                id = System.nanoTime(),
                                text = cleanText,
                                isPartDone = false,
                                isDone = false,
                                dueDate = if (
                                    storageKey == "work_today" ||
                                    storageKey == "personal_tasks"
                                ) {
                                    LocalDate.now().toString()
                                } else {
                                    null
                                }
                            )
                        )
                        saveChecklist(context, storageKey, checklistItems)
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp)
            ) {
                Text("Add")
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (checklistItems.isEmpty()) {
            Text(
                text = "Nothing here yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            checklistItems.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                                checklistItems.removeAt(index)
                                saveChecklist(context, storageKey, checklistItems)
                            }
                        ) {
                            Text("Delete")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.isPartDone,
                                onCheckedChange = { checked ->
                                    checklistItems[index] = item.copy(
                                        isPartDone = checked,
                                        isDone = false
                                    )
                                    saveChecklist(context, storageKey, checklistItems)
                                }
                            )
                            Text("Part done")
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = item.isDone,
                                onCheckedChange = { checked ->
                                    checklistItems[index] = item.copy(
                                        isPartDone = false,
                                        isDone = checked
                                    )
                                    saveChecklist(context, storageKey, checklistItems)
                                }
                            )
                            Text("Completed")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarAppointmentsSection() {
    val context = LocalContext.current
    var hasCalendarPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var refreshToken by remember { mutableStateOf(0) }
    val appointments = remember(hasCalendarPermission, refreshToken) {
        if (hasCalendarPermission) {
            loadUpcomingAppointments(context)
        } else {
            emptyList()
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCalendarPermission = granted
        if (granted) refreshToken += 1
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Upcoming appointments",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "From your phone calendar",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (hasCalendarPermission) {
            TextButton(onClick = { refreshToken += 1 }) {
                Text("Refresh")
            }
        }
    }

    if (!hasCalendarPermission) {
        Text(
            text = "Allow calendar access to show appointments here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Connect Calendar")
        }
    } else if (appointments.isEmpty()) {
        Text(
            text = "No appointments in the next 30 days.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        appointments.forEach { appointment ->
            OutlinedButton(
                onClick = { openCalendarAppointment(context, appointment.eventId) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.Start
                ) {
                    Text(
                        text = appointment.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = formatAppointmentTime(appointment),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    appointment.location
                        ?.takeIf { it.isNotBlank() }
                        ?.let { location ->
                            Text(
                                text = location,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                }
            }
        }
    }
}

@Composable
private fun WebsitePanel() {
    val context = LocalContext.current
    val customWebsites = remember {
        mutableStateListOf<ShortcutItem>().apply {
            addAll(loadCustomWebsites(context))
        }
    }
    var websiteName by rememberSaveable { mutableStateOf("") }
    var websiteAddress by rememberSaveable { mutableStateOf("") }

    DashboardCard(title = "Websites") {
        websiteShortcuts.chunked(2).forEach { shortcutRow ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                shortcutRow.forEach { shortcut ->
                    OutlinedButton(
                        onClick = { openShortcut(context, shortcut) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                    ) {
                        Text(shortcut.label)
                    }
                }
            }
        }

        if (customWebsites.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Your websites",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            customWebsites.forEachIndexed { index, website ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { openShortcut(context, website) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(website.label)
                    }
                    TextButton(
                        onClick = {
                            customWebsites.removeAt(index)
                            saveCustomWebsites(context, customWebsites)
                        }
                    ) {
                        Text("Delete")
                    }
                }
            }
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant
        )
        Text(
            text = "Add a website",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        OutlinedTextField(
            value = websiteName,
            onValueChange = { websiteName = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Website name") },
            singleLine = true
        )
        OutlinedTextField(
            value = websiteAddress,
            onValueChange = { websiteAddress = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Website address") },
            placeholder = { Text("example.com") },
            singleLine = true
        )
        Button(
            onClick = {
                val cleanName = websiteName.trim()
                val cleanAddress = normaliseWebsiteAddress(websiteAddress)

                if (cleanName.isNotEmpty() && cleanAddress.isNotEmpty()) {
                    customWebsites.add(
                        ShortcutItem(
                            label = cleanName,
                            url = cleanAddress
                        )
                    )
                    saveCustomWebsites(context, customWebsites)
                    websiteName = ""
                    websiteAddress = ""
                }
            },
            enabled = websiteName.isNotBlank() && websiteAddress.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Add website")
        }
    }
}

@Composable
private fun ShortcutPanel(
    title: String,
    shortcuts: List<ShortcutItem>
) {
    val context = LocalContext.current

    DashboardCard(title = title) {
        shortcuts.chunked(2).forEach { shortcutRow ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                shortcutRow.forEach { shortcut ->
                    OutlinedButton(
                        onClick = { openShortcut(context, shortcut) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
                    ) {
                        Text(shortcut.label)
                    }
                }
                if (shortcutRow.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun DashboardCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

private fun openShortcut(context: Context, shortcut: ShortcutItem) {
    val packageName = shortcut.packageName

    if (packageName != null) {
        val appIntent = context.packageManager
            .getLaunchIntentForPackage(packageName)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        if (appIntent != null) {
            try {
                context.startActivity(appIntent)
                return
            } catch (_: Exception) {
                // Continue to the Play Store fallback below.
            }
        }

        val playStoreIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=$packageName")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            context.startActivity(playStoreIntent)
            return
        } catch (_: Exception) {
            val browserStoreIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
            )

            try {
                context.startActivity(browserStoreIntent)
                return
            } catch (_: Exception) {
                showOpenError(context, shortcut.label)
                return
            }
        }
    }

    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(shortcut.url))
        )
    } catch (_: Exception) {
        showOpenError(context, shortcut.label)
    }
}

private val shoppingCommandPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?(?:add|and|put)\s+(.+?)\s+(?:to|on|in)\s+(?:(?:the|my)\s+)?(?:(food|general|grocery)\s+)?shopping(?:\s+list)?(?:\s+please)?[.!]?\s*$"""
)

private fun parseShoppingCommand(spoken: String): ShoppingCommand? {
    val match = shoppingCommandPattern.matchEntire(spoken.trim()) ?: return null
    val items = match.groupValues[1]
        .replace(Regex("(?i)\\s+and\\s+"), ",")
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    if (items.isEmpty()) return null

    val listType = match.groupValues[2].lowercase(Locale.UK)
    val isGeneral = listType == "general"

    return ShoppingCommand(
        items = items,
        storageKey = if (isGeneral) "general_shopping" else "food_shopping",
        listLabel = if (isGeneral) "General Shopping" else "Food Shopping"
    )
}

private fun addShoppingItems(
    context: Context,
    command: ShoppingCommand
): Int {
    val savedItems = loadChecklist(context, command.storageKey).toMutableList()
    val firstId = System.nanoTime()

    command.items.forEachIndexed { index, itemText ->
        savedItems.add(
            ChecklistItem(
                id = firstId + index,
                text = itemText,
                isPartDone = false,
                isDone = false
            )
        )
    }

    saveChecklist(context, command.storageKey, savedItems)
    return command.items.size
}

private val calendarCommandTimeFirstPattern = Regex(
    """(?i)^\s*(?:please\s+)?add\s+(?:(?:the|a)\s+)?(.+?)\s+at\s+(\d{1,2})(?:(?::|\.)(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\s+on\s+(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]+)(?:\s+(\d{4}))?(?:\s+please)?\s*$"""
)

private val calendarCommandDateFirstPattern = Regex(
    """(?i)^\s*(?:please\s+)?add\s+(?:(?:the|a)\s+)?(.+?)\s+on\s+(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]+)(?:\s+(\d{4}))?\s+(?:(?:at|for)\s+)?(\d{1,2})(?:(?::|\.)(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?(?:\s+please)?\s*$"""
)

private fun parseCalendarCommand(spoken: String): CalendarCommand? {
    val cleaned = spoken
        .replace(",", "")
        .replace(Regex("\\s+"), " ")
        .trim()

    calendarCommandTimeFirstPattern.matchEntire(cleaned)?.let { match ->
        return createCalendarCommand(
            titleText = match.groupValues[1],
            hourText = match.groupValues[2],
            minuteText = match.groupValues[3],
            meridiemText = match.groupValues[4],
            dayText = match.groupValues[5],
            monthText = match.groupValues[6],
            yearText = match.groupValues[7]
        )
    }

    calendarCommandDateFirstPattern.matchEntire(cleaned)?.let { match ->
        return createCalendarCommand(
            titleText = match.groupValues[1],
            hourText = match.groupValues[5],
            minuteText = match.groupValues[6],
            meridiemText = match.groupValues[7],
            dayText = match.groupValues[2],
            monthText = match.groupValues[3],
            yearText = match.groupValues[4]
        )
    }

    return null
}

private fun createCalendarCommand(
    titleText: String,
    hourText: String,
    minuteText: String,
    meridiemText: String,
    dayText: String,
    monthText: String,
    yearText: String
): CalendarCommand? {
    val title = titleText.trim()
    val rawHour = hourText.toIntOrNull() ?: return null
    val minute = minuteText.ifBlank { "0" }.toIntOrNull() ?: return null
    val meridiem = meridiemText.replace(".", "").lowercase(Locale.UK)
    val day = dayText.toIntOrNull() ?: return null
    val month = parseMonth(monthText) ?: return null
    val suppliedYear = yearText.toIntOrNull()

    if (title.isBlank() || minute !in 0..59) return null

    val hour = when {
        meridiem == "am" && rawHour in 1..12 -> if (rawHour == 12) 0 else rawHour
        meridiem == "pm" && rawHour in 1..12 -> if (rawHour == 12) 12 else rawHour + 12
        meridiem.isBlank() && rawHour in 0..23 -> rawHour
        else -> return null
    }

    val now = LocalDateTime.now()
    val year = suppliedYear ?: now.year

    return try {
        var start = LocalDateTime.of(year, month, day, hour, minute)
        if (suppliedYear == null && !start.isAfter(now)) {
            start = start.plusYears(1)
        }
        CalendarCommand(title = title, start = start)
    } catch (_: DateTimeException) {
        null
    }
}

private fun parseMonth(value: String): Int? = when (
    value.lowercase(Locale.UK).take(3)
) {
    "jan" -> 1
    "feb" -> 2
    "mar" -> 3
    "apr" -> 4
    "may" -> 5
    "jun" -> 6
    "jul" -> 7
    "aug" -> 8
    "sep" -> 9
    "oct" -> 10
    "nov" -> 11
    "dec" -> 12
    else -> null
}

private fun insertCalendarEvent(
    context: Context,
    command: CalendarCommand
): String {
    val calendarId = findWritableCalendarId(context)
        ?: return "No writable calendar was found on this phone."

    return try {
        val zoneId = ZoneId.systemDefault()
        val startMillis = command.start
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()
        val eventValues = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, command.title)
            put(CalendarContract.Events.DTSTART, startMillis)
            put(CalendarContract.Events.DTEND, startMillis + 60 * 60 * 1000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, zoneId.id)
            put(CalendarContract.Events.HAS_ALARM, 1)
        }

        val eventUri = context.contentResolver.insert(
            CalendarContract.Events.CONTENT_URI,
            eventValues
        ) ?: return "Brian could not add the appointment."

        val eventId = ContentUris.parseId(eventUri)
        val reminderValues = ContentValues().apply {
            put(CalendarContract.Reminders.EVENT_ID, eventId)
            put(CalendarContract.Reminders.MINUTES, 30)
            put(
                CalendarContract.Reminders.METHOD,
                CalendarContract.Reminders.METHOD_ALERT
            )
        }
        context.contentResolver.insert(
            CalendarContract.Reminders.CONTENT_URI,
            reminderValues
        )

        val dateText = command.start.format(
            DateTimeFormatter.ofPattern(
                "HH:mm 'on' d MMMM yyyy",
                Locale.UK
            )
        )
        "${command.title} added for $dateText."
    } catch (_: SecurityException) {
        "Calendar permission is needed before Brian can add appointments."
    } catch (_: Exception) {
        "Brian could not add the appointment."
    }
}

private fun findWritableCalendarId(context: Context): Long? {
    val projection = arrayOf(
        CalendarContract.Calendars._ID,
        CalendarContract.Calendars.IS_PRIMARY,
        CalendarContract.Calendars.ACCOUNT_TYPE
    )
    val selection =
        "${CalendarContract.Calendars.VISIBLE}=1 AND " +
            "${CalendarContract.Calendars.SYNC_EVENTS}=1 AND " +
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL}>=?"
    val selectionArgs = arrayOf(
        CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()
    )

    var fallback: Long? = null
    var primary: Long? = null
    var googlePrimary: Long? = null

    context.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        projection,
        selection,
        selectionArgs,
        null
    )?.use { cursor ->
        val idIndex = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
        val primaryIndex = cursor.getColumnIndexOrThrow(
            CalendarContract.Calendars.IS_PRIMARY
        )
        val accountTypeIndex = cursor.getColumnIndexOrThrow(
            CalendarContract.Calendars.ACCOUNT_TYPE
        )

        while (cursor.moveToNext()) {
            val id = cursor.getLong(idIndex)
            val isPrimary = cursor.getInt(primaryIndex) == 1
            val accountType = cursor.getString(accountTypeIndex)

            if (fallback == null) fallback = id
            if (isPrimary && primary == null) primary = id
            if (isPrimary && accountType == "com.google") {
                googlePrimary = id
                break
            }
        }
    }

    return googlePrimary ?: primary ?: fallback
}

private fun loadUpcomingAppointments(
    context: Context,
    daysAhead: Long = 30,
    maximumResults: Int = 12
): List<CalendarAppointment> {
    if (
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CALENDAR
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }

    val startMillis = System.currentTimeMillis()
    val endMillis = startMillis + Duration.ofDays(daysAhead).toMillis()
    val instancesUri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { builder ->
        ContentUris.appendId(builder, startMillis)
        ContentUris.appendId(builder, endMillis)
    }.build()
    val projection = arrayOf(
        CalendarContract.Instances.EVENT_ID,
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.EVENT_LOCATION
    )

    return try {
        buildList {
            context.contentResolver.query(
                instancesUri,
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(
                    CalendarContract.Instances.EVENT_ID
                )
                val titleIndex = cursor.getColumnIndexOrThrow(
                    CalendarContract.Instances.TITLE
                )
                val startIndex = cursor.getColumnIndexOrThrow(
                    CalendarContract.Instances.BEGIN
                )
                val allDayIndex = cursor.getColumnIndexOrThrow(
                    CalendarContract.Instances.ALL_DAY
                )
                val locationIndex = cursor.getColumnIndexOrThrow(
                    CalendarContract.Instances.EVENT_LOCATION
                )

                while (cursor.moveToNext() && size < maximumResults) {
                    add(
                        CalendarAppointment(
                            eventId = cursor.getLong(idIndex),
                            title = cursor.getString(titleIndex)
                                ?.takeIf { it.isNotBlank() }
                                ?: "Calendar appointment",
                            startMillis = cursor.getLong(startIndex),
                            allDay = cursor.getInt(allDayIndex) == 1,
                            location = cursor.getString(locationIndex)
                        )
                    )
                }
            }
        }
    } catch (_: SecurityException) {
        emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

private fun formatAppointmentTime(appointment: CalendarAppointment): String {
    val date = if (appointment.allDay) {
        Instant.ofEpochMilli(appointment.startMillis)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
    } else {
        Instant.ofEpochMilli(appointment.startMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
    }
    val dayText = when (date) {
        LocalDate.now() -> "Today"
        LocalDate.now().plusDays(1) -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK))
    }

    if (appointment.allDay) return "$dayText • All day"

    val timeText = Instant.ofEpochMilli(appointment.startMillis)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("HH:mm", Locale.UK))
    return "$dayText • $timeText"
}

private fun openCalendarAppointment(context: Context, eventId: Long) {
    val eventUri = ContentUris.withAppendedId(
        CalendarContract.Events.CONTENT_URI,
        eventId
    )

    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, eventUri))
    } catch (_: Exception) {
        Toast.makeText(
            context,
            "Unable to open this appointment.",
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun showOpenError(context: Context, label: String) {
    Toast.makeText(
        context,
        "Unable to open $label",
        Toast.LENGTH_SHORT
    ).show()
}

private fun normaliseWebsiteAddress(address: String): String {
    val cleaned = address.trim()
    if (cleaned.isEmpty()) return ""

    return if (
        cleaned.startsWith("https://", ignoreCase = true) ||
        cleaned.startsWith("http://", ignoreCase = true)
    ) {
        cleaned
    } else {
        "https://$cleaned"
    }
}

private fun loadCustomWebsites(context: Context): List<ShortcutItem> {
    val saved = context
        .getSharedPreferences("ai_brian_websites", Context.MODE_PRIVATE)
        .getString("custom_websites", null)
        ?: return emptyList()

    return try {
        val json = JSONArray(saved)
        buildList {
            for (index in 0 until json.length()) {
                val website = json.getJSONObject(index)
                add(
                    ShortcutItem(
                        label = website.getString("label"),
                        url = website.getString("url")
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveCustomWebsites(
    context: Context,
    websites: List<ShortcutItem>
) {
    val json = JSONArray()
    websites.forEach { website ->
        json.put(
            JSONObject()
                .put("label", website.label)
                .put("url", website.url)
        )
    }

    context
        .getSharedPreferences("ai_brian_websites", Context.MODE_PRIVATE)
        .edit()
        .putString("custom_websites", json.toString())
        .apply()
}

private fun loadChecklist(
    context: Context,
    storageKey: String
): List<ChecklistItem> {
    val saved = context
        .getSharedPreferences("ai_brian_lists", Context.MODE_PRIVATE)
        .getString(storageKey, null)
        ?: return emptyList()

    return try {
        val json = JSONArray(saved)
        var needsDateMigration = false
        val items = buildList {
            for (index in 0 until json.length()) {
                val item = json.getJSONObject(index)
                val savedDueDate = item.optString("dueDate")
                    .takeIf { it.isNotBlank() }
                val isDailyTaskList = storageKey == "work_today" ||
                    storageKey == "personal_tasks"
                if (savedDueDate == null && isDailyTaskList) {
                    needsDateMigration = true
                }
                add(
                    ChecklistItem(
                        id = item.getLong("id"),
                        text = item.getString("text"),
                        isPartDone = item.optBoolean("partDone", false),
                        isDone = item.optBoolean("done", false),
                        dueDate = savedDueDate ?: if (isDailyTaskList) {
                            LocalDate.now().toString()
                        } else {
                            null
                        }
                    )
                )
            }
        }
        if (needsDateMigration) {
            saveChecklist(context, storageKey, items)
        }
        items
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveChecklist(
    context: Context,
    storageKey: String,
    items: List<ChecklistItem>
) {
    val json = JSONArray()
    items.forEach { item ->
        json.put(
            JSONObject()
                .put("id", item.id)
                .put("text", item.text)
                .put("partDone", item.isPartDone)
                .put("done", item.isDone)
                .apply {
                    item.dueDate?.let { put("dueDate", it) }
                }
        )
    }

    context
        .getSharedPreferences("ai_brian_lists", Context.MODE_PRIVATE)
        .edit()
        .putString(storageKey, json.toString())
        .apply()
}
