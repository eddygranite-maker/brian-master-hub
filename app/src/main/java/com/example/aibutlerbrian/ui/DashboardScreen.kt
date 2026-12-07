package com.example.aibutlerbrian.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import com.example.aibutlerbrian.voice.RealtimeVoiceActivity

private data class HomeTile(
    val route: String,
    val badge: String,
    val title: String,
    val subtitle: String
)

private val homeTiles = listOf(
    HomeTile("entertainment", "📺", "Entertainment", "TV, Music & Lights"),
    HomeTile("schedule", "✓", "Schedule", "Tasks & Dates"),
    HomeTile("comms", "✉", "Comms", "Mail & Messages"),
    HomeTile("apps", "⊞", "Apps", "Plants, Meds & More"),
    HomeTile("shopping", "🧺", "Shopping", "Lists & Amazon"),
    HomeTile("work", "✦", "Work", "Links, Agents & Ideas")
)

@Composable
fun DashboardScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var currentRoute by rememberSaveable { mutableStateOf("home") }
    var voiceMessage by rememberSaveable {
        mutableStateOf("Say a command or start a live conversation with Brian.")
    }
    var pendingCalendarCommand by remember { mutableStateOf<CalendarCommand?>(null) }
    var checklistRefreshToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        MorningBriefingScheduler.ensureScheduled(context)
    }

    fun navigateUp() {
        currentRoute = if (currentRoute.contains('/')) {
            currentRoute.substringBefore('/')
        } else {
            "home"
        }
    }

    BackHandler(enabled = currentRoute != "home") {
        navigateUp()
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
                    voiceMessage = if (addedCount == 1) {
                        "${shoppingCommand.items.first()} added to ${shoppingCommand.listLabel}."
                    } else {
                        "$addedCount items added to ${shoppingCommand.listLabel}."
                    }
                    Toast.makeText(context, voiceMessage, Toast.LENGTH_LONG).show()
                } else {
                    val calendarCommand = parseCalendarCommand(spoken)
                    if (calendarCommand == null) {
                        voiceMessage = "Heard: \"$spoken\". Try: Add milk to food shopping."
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

    fun launchVoiceCommand() {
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
    }

    fun launchLiveVoice() {
        context.startActivity(Intent(context, RealtimeVoiceActivity::class.java))
    }

    when (currentRoute) {
        "home" -> HomeHubScreen(
            modifier = modifier,
            voiceMessage = voiceMessage,
            onOpenTile = { route -> currentRoute = route },
            onTalkToBrian = ::launchVoiceCommand,
            onLiveVoice = ::launchLiveVoice
        )

        // 1. Entertainment
        "entertainment" -> EntertainmentScreen(
            modifier = modifier,
            onOpenTv = { currentRoute = "entertainment/tv" },
            onOpenStreaming = { currentRoute = "entertainment/streaming" },
            onOpenMusic = { currentRoute = "entertainment/music" },
            onOpenWatchlist = { currentRoute = "entertainment/watchlist" },
            onOpenLighting = { currentRoute = "entertainment/lighting" },
            onBack = { currentRoute = "home" }
        )

        "entertainment/tv" -> TvRemoteScreen(
            modifier = modifier,
            onBack = { currentRoute = "entertainment" }
        )

        "entertainment/streaming" -> StreamingScreen(
            modifier = modifier,
            onOpenTvRemote = { currentRoute = "entertainment/tv" },
            onBack = { currentRoute = "entertainment" }
        )

        "entertainment/music" -> MusicControlScreen(
            modifier = modifier,
            onOpenTvRemote = { currentRoute = "entertainment/tv" },
            onBack = { currentRoute = "entertainment" }
        )

        "entertainment/watchlist" -> SavedChecklistScreen(
            title = "Watchlist",
            subtitle = "Shows & films to watch",
            storageKey = "watchlist",
            itemPlaceholder = "Add show or film",
            onBack = { currentRoute = "entertainment" },
            modifier = modifier
        )

        "entertainment/lighting" -> LightingScreen(
            modifier = modifier,
            onOpenStreaming = { currentRoute = "entertainment/streaming" },
            onBack = { currentRoute = "entertainment" }
        )

        // 2. Schedule
        "schedule" -> ScheduleScreen(
            modifier = modifier,
            onOpenTodoToday = { currentRoute = "schedule/today" },
            onOpenTodoWeek = { currentRoute = "schedule/week" },
            onOpenAppointments = { currentRoute = "schedule/appointments" },
            onBack = { currentRoute = "home" }
        )

        "schedule/today" -> SavedChecklistScreen(
            title = "To-Do Today",
            subtitle = "Today's tasks",
            storageKey = "work_today",
            itemPlaceholder = "Add a task for today",
            onBack = { currentRoute = "schedule" },
            modifier = modifier
        )

        "schedule/week" -> SavedChecklistScreen(
            title = "To-Do This Week",
            subtitle = "This week's tasks",
            storageKey = "work_week",
            itemPlaceholder = "Add a task for this week",
            onBack = { currentRoute = "schedule" },
            modifier = modifier
        )

        "schedule/appointments" -> AppointmentsScreen(
            modifier = modifier,
            onBack = { currentRoute = "schedule" }
        )

        // 3. Comms
        "comms" -> CommsScreen(
            modifier = modifier,
            onBack = { currentRoute = "home" }
        )

        // 4. Apps
        "apps" -> AppsHubScreen(
            modifier = modifier,
            onOpenPlants = { currentRoute = "apps/plants" },
            onOpenMeds = { currentRoute = "apps/meds" },
            onOpenSleep = { currentRoute = "apps/sleep" },
            onOpenMenu = { currentRoute = "apps/menu" },
            onBack = { currentRoute = "home" }
        )

        "apps/plants" -> SavedNotesChecklistScreen(
            title = "Plants",
            subtitle = "Watering & plant care",
            checklistKey = "app_plants",
            noteKey = "note_plants",
            itemPlaceholder = "Add plant task",
            notePlaceholder = "Plant care notes…",
            onBack = { currentRoute = "apps" },
            modifier = modifier
        )

        "apps/meds" -> SavedNotesChecklistScreen(
            title = "Meds",
            subtitle = "Medications & schedule",
            checklistKey = "app_meds",
            noteKey = "note_meds",
            itemPlaceholder = "Add medication",
            notePlaceholder = "Dosage or refill notes…",
            onBack = { currentRoute = "apps" },
            modifier = modifier
        )

        "apps/sleep" -> SavedNotesChecklistScreen(
            title = "Sleep",
            subtitle = "Sleep log & bedtime routine",
            checklistKey = "app_sleep",
            noteKey = "note_sleep",
            itemPlaceholder = "Add sleep note or habit",
            notePlaceholder = "Sleep observations…",
            onBack = { currentRoute = "apps" },
            modifier = modifier
        )

        "apps/menu" -> SavedNotesChecklistScreen(
            title = "Menu",
            subtitle = "Meal plan & recipe notes",
            checklistKey = "app_menu",
            noteKey = "note_menu",
            itemPlaceholder = "Add meal or dish",
            notePlaceholder = "Weekly menu notes…",
            onBack = { currentRoute = "apps" },
            modifier = modifier
        )

        // 5. Shopping
        "shopping" -> ShoppingScreen(
            modifier = modifier,
            onOpenFoodShop = { currentRoute = "shopping/food" },
            onOpenGeneralShop = { currentRoute = "shopping/general" },
            onBack = { currentRoute = "home" }
        )

        "shopping/food" -> SavedChecklistScreen(
            title = "Food Shop List",
            subtitle = "Groceries & food items",
            storageKey = "food_shopping",
            refreshToken = checklistRefreshToken,
            itemPlaceholder = "Add grocery item",
            onBack = { currentRoute = "shopping" },
            modifier = modifier
        )

        "shopping/general" -> SavedChecklistScreen(
            title = "General Shop List",
            subtitle = "Household & general shopping",
            storageKey = "general_shopping",
            refreshToken = checklistRefreshToken,
            itemPlaceholder = "Add shopping item",
            onBack = { currentRoute = "shopping" },
            modifier = modifier
        )

        // 6. Work
        "work" -> WorkScreen(
            modifier = modifier,
            onOpenWebsites = { currentRoute = "work/websites" },
            onOpenAgents = { currentRoute = "work/agents" },
            onOpenAppsIWant = { currentRoute = "work/apps_wanted" },
            onOpenNewIdeas = { currentRoute = "work/new_ideas" },
            onBack = { currentRoute = "home" }
        )

        "work/websites" -> SavedLinksScreen(
            title = "Websites",
            subtitle = "Saved work websites & links",
            storageKey = "custom_websites",
            defaultLinks = defaultWebsiteLinks,
            nameLabel = "Website name",
            urlLabel = "Website URL",
            requireUrl = true,
            onBack = { currentRoute = "work" },
            modifier = modifier
        )

        "work/agents" -> SavedLinksScreen(
            title = "Agents",
            subtitle = "AI assistants & saved agent links",
            storageKey = "work_agents",
            defaultLinks = defaultAgentLinks,
            nameLabel = "Agent name",
            urlLabel = "Agent URL",
            requireUrl = true,
            onBack = { currentRoute = "work" },
            modifier = modifier
        )

        "work/apps_wanted" -> SavedLinksScreen(
            title = "Apps I Want",
            subtitle = "Saved wishlist of apps & links",
            storageKey = "work_apps_wanted",
            nameLabel = "App or tool name",
            urlLabel = "Link (optional)",
            requireUrl = false,
            onBack = { currentRoute = "work" },
            modifier = modifier
        )

        "work/new_ideas" -> SavedNotesChecklistScreen(
            title = "New Ideas",
            subtitle = "Saved ideas & project notes",
            checklistKey = "work_new_ideas",
            noteKey = "note_work_new_ideas",
            itemPlaceholder = "Add a new idea",
            notePlaceholder = "Jot down idea notes…",
            onBack = { currentRoute = "work" },
            modifier = modifier
        )

        else -> HomeHubScreen(
            modifier = modifier,
            voiceMessage = voiceMessage,
            onOpenTile = { route -> currentRoute = route },
            onTalkToBrian = ::launchVoiceCommand,
            onLiveVoice = ::launchLiveVoice
        )
    }
}

@Composable
private fun HomeHubScreen(
    voiceMessage: String,
    onOpenTile: (String) -> Unit,
    onTalkToBrian: () -> Unit,
    onLiveVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns = if (isLandscape) 3 else 2
    val rows = homeTiles.chunked(columns)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Compact header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "AI Brian",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = "Hub",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }

        // Non-scrolling adaptive 2x3 (portrait) / 3x2 (landscape) Material 3 Card grid
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            rows.forEach { rowTiles ->
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    rowTiles.forEach { tile ->
                        HomeHubTileCard(
                            tile = tile,
                            compact = isLandscape,
                            onClick = { onOpenTile(tile.route) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        // Pinned bottom Brian voice trigger dock
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 2.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onTalkToBrian,
                        modifier = Modifier.weight(1.25f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "🎙 Talk to Brian",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = onLiveVoice,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Live Voice",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = voiceMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HomeHubTileCard(
    tile: HomeTile,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (compact) 12.dp else 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 36.dp else 44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = tile.badge,
                    fontSize = if (compact) 18.sp else 21.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tile.title,
                    style = if (compact) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
