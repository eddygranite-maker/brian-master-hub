package com.example.aibutlerbrian.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SmartTriggerManager
import com.example.aibutlerbrian.voice.RealtimeVoiceActivity

private enum class MainTab(
    val label: String,
    val icon: String,
) {
    REMOTE("Remote", "📺"),
    LIGHTING("Lighting", "💡"),
    STREAMING("Streaming", "▶"),
    OTHERS("Others", "⊞"),
    BRIAN_SETTINGS("Brian", "✦"),
}

private data class OthersTile(
    val route: String,
    val badge: String,
    val title: String,
    val subtitle: String,
)

private val othersHubTiles = listOf(
    OthersTile("others/music", "♫", "Music", "YouTube & YT Music"),
    OthersTile("others/watchlist", "🎬", "Watchlist", "Shows & films"),
    OthersTile("others/shopping", "🧺", "Shopping", "Lists & Amazon"),
    OthersTile("others/schedule", "✓", "Schedule", "Tasks & dates"),
    OthersTile("others/comms", "✉", "Comms", "Mail & messages"),
    OthersTile("others/apps", "⊞", "Apps", "Plants, Meds & more"),
    OthersTile("others/work", "✦", "Work", "Links, Agents & ideas"),
)

@Composable
fun DashboardScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    var activeTabName by rememberSaveable { mutableStateOf(MainTab.REMOTE.name) }
    val activeTab = MainTab.entries.firstOrNull { it.name == activeTabName } ?: MainTab.REMOTE

    // Dedicated full-page sub-routes:
    // - "lighting/setup" -> Page 3 (Lighting Setup)
    // - "others/..."     -> Secondary hubs opened from Page 5 (Others)
    var subRoute by rememberSaveable { mutableStateOf<String?>(null) }

    var voiceMessage by rememberSaveable {
        mutableStateOf("Tap Talk to Brian to start a direct Gemini Live conversation.")
    }

    LaunchedEffect(Unit) {
        MorningBriefingScheduler.ensureScheduled(context)
        LightingSceneStore.ensureLoaded(context)
        LightingAutomationManager.syncAllSchedules(context)
        SmartTriggerManager.syncAll(context)
    }

    fun selectTab(tab: MainTab) {
        activeTabName = tab.name
        subRoute = null
    }

    fun navigateUp() {
        val current = subRoute
        if (current != null) {
            when {
                current == "lighting/setup" -> {
                    activeTabName = MainTab.LIGHTING.name
                    subRoute = null
                }
                current.count { it == '/' } >= 2 -> {
                    // e.g. "others/shopping/food" -> "others/shopping"
                    subRoute = current.substringBeforeLast('/')
                }
                else -> {
                    subRoute = null
                }
            }
        } else if (activeTab != MainTab.REMOTE) {
            activeTabName = MainTab.REMOTE.name
        }
    }

    BackHandler(enabled = subRoute != null || activeTab != MainTab.REMOTE) {
        navigateUp()
    }

    fun launchLiveVoice() {
        context.startActivity(Intent(context, RealtimeVoiceActivity::class.java))
    }

    Column(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (val route = subRoute) {
                // Page 3: Dedicated Lighting Setup
                "lighting/setup" -> LightingSetupScreen(
                    onBack = {
                        activeTabName = MainTab.LIGHTING.name
                        subRoute = null
                    },
                    onOpenStreaming = { selectTab(MainTab.STREAMING) },
                )

                // Secondary Hubs opened from Page 5 (Others)
                "others/music" -> MusicControlScreen(
                    onOpenTvRemote = { selectTab(MainTab.REMOTE) },
                    onBack = { subRoute = null },
                )

                "others/watchlist" -> SavedChecklistScreen(
                    title = "Watchlist",
                    subtitle = "Shows & films to watch",
                    storageKey = "watchlist",
                    itemPlaceholder = "Add show or film",
                    onBack = { subRoute = null },
                )

                "others/shopping" -> ShoppingScreen(
                    onOpenFoodShop = { subRoute = "others/shopping/food" },
                    onOpenGeneralShop = { subRoute = "others/shopping/general" },
                    onBack = { subRoute = null },
                )

                "others/shopping/food" -> SavedChecklistScreen(
                    title = "Food Shop List",
                    subtitle = "Groceries & food items",
                    storageKey = "food_shopping",
                    itemPlaceholder = "Add grocery item",
                    onBack = { subRoute = "others/shopping" },
                )

                "others/shopping/general" -> SavedChecklistScreen(
                    title = "General Shop List",
                    subtitle = "Household & general shopping",
                    storageKey = "general_shopping",
                    itemPlaceholder = "Add shopping item",
                    onBack = { subRoute = "others/shopping" },
                )

                "others/schedule" -> ScheduleScreen(
                    onOpenTodoToday = { subRoute = "others/schedule/today" },
                    onOpenTodoWeek = { subRoute = "others/schedule/week" },
                    onOpenAppointments = { subRoute = "others/schedule/appointments" },
                    onBack = { subRoute = null },
                )

                "others/schedule/today" -> SavedChecklistScreen(
                    title = "To-Do Today",
                    subtitle = "Today's tasks",
                    storageKey = "work_today",
                    itemPlaceholder = "Add a task for today",
                    onBack = { subRoute = "others/schedule" },
                )

                "others/schedule/week" -> SavedChecklistScreen(
                    title = "To-Do This Week",
                    subtitle = "This week's tasks",
                    storageKey = "work_week",
                    itemPlaceholder = "Add a task for this week",
                    onBack = { subRoute = "others/schedule" },
                )

                "others/schedule/appointments" -> AppointmentsScreen(
                    onBack = { subRoute = "others/schedule" },
                )

                "others/comms" -> CommsScreen(
                    onBack = { subRoute = null },
                )

                "others/apps" -> AppsHubScreen(
                    onOpenPlants = { subRoute = "others/apps/plants" },
                    onOpenMeds = { subRoute = "others/apps/meds" },
                    onOpenSleep = { subRoute = "others/apps/sleep" },
                    onOpenMenu = { subRoute = "others/apps/menu" },
                    onBack = { subRoute = null },
                )

                "others/apps/plants" -> SavedNotesChecklistScreen(
                    title = "Plants",
                    subtitle = "Watering & plant care",
                    checklistKey = "app_plants",
                    noteKey = "note_plants",
                    itemPlaceholder = "Add plant task",
                    notePlaceholder = "Plant care notes…",
                    onBack = { subRoute = "others/apps" },
                )

                "others/apps/meds" -> SavedNotesChecklistScreen(
                    title = "Meds",
                    subtitle = "Medications & schedule",
                    checklistKey = "app_meds",
                    noteKey = "note_meds",
                    itemPlaceholder = "Add medication",
                    notePlaceholder = "Dosage or refill notes…",
                    onBack = { subRoute = "others/apps" },
                )

                "others/apps/sleep" -> SavedNotesChecklistScreen(
                    title = "Sleep",
                    subtitle = "Sleep log & bedtime routine",
                    checklistKey = "app_sleep",
                    noteKey = "note_sleep",
                    itemPlaceholder = "Add sleep note or habit",
                    notePlaceholder = "Sleep observations…",
                    onBack = { subRoute = "others/apps" },
                )

                "others/apps/menu" -> SavedNotesChecklistScreen(
                    title = "Menu",
                    subtitle = "Meal plan & recipe notes",
                    checklistKey = "app_menu",
                    noteKey = "note_menu",
                    itemPlaceholder = "Add meal or dish",
                    notePlaceholder = "Weekly menu notes…",
                    onBack = { subRoute = "others/apps" },
                )

                "others/work" -> WorkScreen(
                    onOpenWebsites = { subRoute = "others/work/websites" },
                    onOpenAgents = { subRoute = "others/work/agents" },
                    onOpenAppsIWant = { subRoute = "others/work/apps_wanted" },
                    onOpenNewIdeas = { subRoute = "others/work/new_ideas" },
                    onBack = { subRoute = null },
                )

                "others/work/websites" -> SavedLinksScreen(
                    title = "Websites",
                    subtitle = "Saved work websites & links",
                    storageKey = "custom_websites",
                    defaultLinks = defaultWebsiteLinks,
                    nameLabel = "Website name",
                    urlLabel = "Website URL",
                    requireUrl = true,
                    onBack = { subRoute = "others/work" },
                )

                "others/work/agents" -> SavedLinksScreen(
                    title = "Agents",
                    subtitle = "AI assistants & saved agent links",
                    storageKey = "work_agents",
                    defaultLinks = defaultAgentLinks,
                    nameLabel = "Agent name",
                    urlLabel = "Agent URL",
                    requireUrl = true,
                    onBack = { subRoute = "others/work" },
                )

                "others/work/apps_wanted" -> SavedLinksScreen(
                    title = "Apps I Want",
                    subtitle = "Saved wishlist of apps & links",
                    storageKey = "work_apps_wanted",
                    nameLabel = "App or tool name",
                    urlLabel = "Link (optional)",
                    requireUrl = false,
                    onBack = { subRoute = "others/work" },
                )

                "others/work/new_ideas" -> SavedNotesChecklistScreen(
                    title = "New Ideas",
                    subtitle = "Saved ideas & project notes",
                    checklistKey = "work_new_ideas",
                    noteKey = "note_work_new_ideas",
                    itemPlaceholder = "Add a new idea",
                    notePlaceholder = "Jot down idea notes…",
                    onBack = { subRoute = "others/work" },
                )

                // Primary 5 Bottom-Nav Tabs
                null -> when (activeTab) {
                    // Page 1: Remote (kept as-is)
                    MainTab.REMOTE -> TvRemoteScreen(
                        onBack = { selectTab(MainTab.LIGHTING) },
                    )

                    // Page 2: Lighting (Clean Daily View -> Setup opens Page 3)
                    MainTab.LIGHTING -> LightingScreen(
                        onOpenSetup = { subRoute = "lighting/setup" },
                    )

                    // Page 4: Streaming (kept as-is)
                    MainTab.STREAMING -> StreamingScreen(
                        onOpenTvRemote = { selectTab(MainTab.REMOTE) },
                        onBack = { selectTab(MainTab.REMOTE) },
                    )

                    // Page 5: Others (Secondary Hubs 2-column grid)
                    MainTab.OTHERS -> OthersHubScreen(
                        onOpenRoute = { target -> subRoute = target },
                    )

                    // Page 6: Live Brian & Settings
                    MainTab.BRIAN_SETTINGS -> BrianAndSettingsScreen(
                        voiceMessage = voiceMessage,
                        onLiveVoice = ::launchLiveVoice,
                        onOpenLightingSetup = {
                            activeTabName = MainTab.LIGHTING.name
                            subRoute = "lighting/setup"
                        },
                        onOpenRemote = { selectTab(MainTab.REMOTE) },
                        onVoiceStatusUpdate = { updated -> voiceMessage = updated },
                    )
                }

                else -> {
                    subRoute = null
                }
            }
        }

        // 5-Tab Bottom Navigation Bar (shown on primary tabs; hidden inside full-page sub-views)
        if (subRoute == null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
            ) {
                MainTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { selectTab(tab) },
                        icon = {
                            Text(
                                text = tab.icon,
                                fontSize = 19.sp,
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Page 5: Others (Secondary Hubs in a clean 2-column tile grid).
 */
@Composable
private fun OthersHubScreen(
    onOpenRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = othersHubTiles.chunked(2)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 12.dp),
        ) {
            Text(
                text = "Others",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Music, Watchlist, Shopping, Schedule, Comms, Apps & Work",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(rows, key = { row -> row.joinToString("_") { it.route } }) { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowTiles.forEach { tile ->
                        OthersHubTileCard(
                            tile = tile,
                            onClick = { onOpenRoute(tile.route) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowTiles.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OthersHubTileCard(
    tile: OthersTile,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tile.badge,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tile.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tile.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
