package com.example.aibutlerbrian.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.briefing.MorningBriefingScheduler
import com.example.aibutlerbrian.lighting.LightingAutomationManager
import com.example.aibutlerbrian.lighting.LightingSceneStore
import com.example.aibutlerbrian.lighting.SmartTriggerManager
import com.example.aibutlerbrian.macros.MacroPrefs
import com.example.aibutlerbrian.ui.theme.ChampagneGold
import com.example.aibutlerbrian.ui.theme.ObsidianBg
import com.example.aibutlerbrian.ui.theme.ObsidianHairline
import com.example.aibutlerbrian.ui.theme.ObsidianSurface
import com.example.aibutlerbrian.ui.theme.ObsidianSurfaceElevated
import com.example.aibutlerbrian.voice.RealtimeVoiceActivity

internal enum class MainTab(
    val label: String,
    val iconType: FlagshipIconType,
) {
    HOME("Home", FlagshipIconType.HOME),
    CINEMA("Cinema", FlagshipIconType.CINEMA),
    LIGHTS("Lights", FlagshipIconType.LIGHTS),
    SYSTEM("System", FlagshipIconType.SYSTEM),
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
    val haptics = LocalHapticFeedback.current

    var activeTabName by rememberSaveable { mutableStateOf(MainTab.HOME.name) }
    val activeTab = MainTab.entries.firstOrNull { it.name == activeTabName } ?: MainTab.HOME

    // Full-page sub-routes accessible from Cinema & System tabs
    var subRoute by rememberSaveable { mutableStateOf<String?>(null) }

    var voiceMessage by rememberSaveable {
        mutableStateOf("Tap Talk to Brian to start a direct Gemini Live conversation.")
    }

    LaunchedEffect(Unit) {
        BoardroomDemoStore.ensureLoaded(context)
        MacroPrefs.loadActivePresetState(context)
        MorningBriefingScheduler.ensureScheduled(context)
        LightingSceneStore.ensureLoaded(context)
        LightingAutomationManager.syncAllSchedules(context)
        SmartTriggerManager.syncAll(context)
    }

    fun selectTab(tab: MainTab) {
        if (tab.name != activeTabName) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        activeTabName = tab.name
        subRoute = null
    }

    fun navigateUp() {
        val current = subRoute
        if (current != null) {
            when {
                current == "cinema/remote" || current == "cinema/streaming" -> {
                    activeTabName = MainTab.CINEMA.name
                    subRoute = null
                }
                current == "system/lighting-setup" || current == "system/voice-briefing" || current == "others" -> {
                    activeTabName = MainTab.SYSTEM.name
                    subRoute = null
                }
                current.count { it == '/' } >= 2 -> {
                    subRoute = current.substringBeforeLast('/')
                }
                current.startsWith("others/") -> {
                    subRoute = "others"
                }
                else -> {
                    subRoute = null
                }
            }
        } else if (activeTab != MainTab.HOME) {
            activeTabName = MainTab.HOME.name
        }
    }

    BackHandler(enabled = subRoute != null || activeTab != MainTab.HOME) {
        navigateUp()
    }

    fun launchLiveVoice() {
        context.startActivity(Intent(context, RealtimeVoiceActivity::class.java))
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            when (subRoute) {
                "cinema/remote" -> TvRemoteScreen(
                    onBack = {
                        activeTabName = MainTab.CINEMA.name
                        subRoute = null
                    },
                )

                "cinema/streaming" -> StreamingScreen(
                    onOpenTvRemote = { subRoute = "cinema/remote" },
                    onBack = {
                        activeTabName = MainTab.CINEMA.name
                        subRoute = null
                    },
                )

                "system/lighting-setup" -> LightingSetupScreen(
                    onBack = {
                        activeTabName = MainTab.SYSTEM.name
                        subRoute = null
                    },
                    onOpenStreaming = {
                        activeTabName = MainTab.CINEMA.name
                        subRoute = null
                    },
                )

                "system/voice-briefing" -> Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = {
                                activeTabName = MainTab.SYSTEM.name
                                subRoute = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, ObsidianHairline),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("← System", fontSize = 12.sp, softWrap = false, maxLines = 1)
                        }
                    }
                    BrianAndSettingsScreen(
                        voiceMessage = voiceMessage,
                        onLiveVoice = ::launchLiveVoice,
                        onOpenLightingSetup = { subRoute = "system/lighting-setup" },
                        onOpenRemote = { subRoute = "cinema/remote" },
                        onVoiceStatusUpdate = { updated -> voiceMessage = updated },
                        modifier = Modifier.weight(1f),
                    )
                }

                "others" -> OthersHubScreen(
                    onBack = {
                        activeTabName = MainTab.SYSTEM.name
                        subRoute = null
                    },
                    onOpenRoute = { target -> subRoute = target },
                )

                "others/music" -> MusicControlScreen(
                    onOpenTvRemote = { subRoute = "cinema/remote" },
                    onBack = { subRoute = "others" },
                )

                "others/watchlist" -> SavedChecklistScreen(
                    title = "Watchlist",
                    subtitle = "Shows & films to watch",
                    storageKey = "watchlist",
                    itemPlaceholder = "Add show or film",
                    onBack = { subRoute = "others" },
                )

                "others/shopping" -> ShoppingScreen(
                    onOpenFoodShop = { subRoute = "others/shopping/food" },
                    onOpenGeneralShop = { subRoute = "others/shopping/general" },
                    onBack = { subRoute = "others" },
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
                    onBack = { subRoute = "others" },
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
                    onBack = { subRoute = "others" },
                )

                "others/apps" -> AppsHubScreen(
                    onOpenPlants = { subRoute = "others/apps/plants" },
                    onOpenMeds = { subRoute = "others/apps/meds" },
                    onOpenSleep = { subRoute = "others/apps/sleep" },
                    onOpenMenu = { subRoute = "others/apps/menu" },
                    onBack = { subRoute = "others" },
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
                    onBack = { subRoute = "others" },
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

                // Clean 4-Tab Primary Views: Home | Cinema | Lights | System
                null -> when (activeTab) {
                    MainTab.HOME -> HomeTabScreen(
                        onLaunchVoice = ::launchLiveVoice,
                        onOpenCinema = { selectTab(MainTab.CINEMA) },
                        onOpenLights = { selectTab(MainTab.LIGHTS) },
                    )

                    MainTab.CINEMA -> CinemaTabScreen(
                        onOpenFullRemote = { subRoute = "cinema/remote" },
                        onOpenAllStreaming = { subRoute = "cinema/streaming" },
                        onLaunchVoice = ::launchLiveVoice,
                    )

                    MainTab.LIGHTS -> LightsTabScreen(
                        onOpenSystem = { selectTab(MainTab.SYSTEM) },
                    )

                    MainTab.SYSTEM -> SystemTabScreen(
                        onOpenFullLightingSetup = { subRoute = "system/lighting-setup" },
                        onOpenVoiceAndBriefing = { subRoute = "system/voice-briefing" },
                        onOpenPersonalHubs = { subRoute = "others" },
                    )
                }

                else -> {
                    subRoute = null
                }
            }
        }

        // Sleek Obsidian 4-Tab Bottom Navigation Bar (full non-truncated labels + bespoke vector icons)
        if (subRoute == null) {
            HorizontalDivider(thickness = 1.dp, color = ObsidianHairline)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = ObsidianSurface,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MainTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        val pillBg by animateColorAsState(
                            targetValue = if (selected) ChampagneGold.copy(alpha = 0.14f) else Color.Transparent,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "navPillBg_${tab.name}",
                        )
                        val contentTint by animateColorAsState(
                            targetValue = if (selected) ChampagneGold else MaterialTheme.colorScheme.onSurfaceVariant,
                            animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                            label = "navTint_${tab.name}",
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(pillBg)
                                .clickable { selectTab(tab) }
                                .padding(vertical = 7.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlagshipVectorIcon(
                                type = tab.iconType,
                                tint = contentTint,
                                size = 21.dp,
                            )
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = contentTint,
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

@Composable
private fun OthersHubScreen(
    onBack: () -> Unit,
    onOpenRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = othersHubTiles.chunked(2)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ObsidianHairline),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("← System", fontSize = 12.sp, softWrap = false, maxLines = 1)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Personal Hubs",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    softWrap = false,
                    maxLines = 1,
                )
                Text(
                    text = "Music, Watchlist, Shopping, Schedule & more",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
        colors = CardDefaults.cardColors(containerColor = ObsidianSurface),
        border = BorderStroke(1.dp, ObsidianHairline),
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
                    .background(ObsidianSurfaceElevated),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = tile.badge,
                    fontSize = 20.sp,
                    color = ChampagneGold,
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
