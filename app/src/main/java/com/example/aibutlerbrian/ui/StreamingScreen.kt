package com.example.aibutlerbrian.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.aibutlerbrian.androidtv.AndroidTvState
import kotlinx.coroutines.launch
import java.util.Locale

private const val STREAMING_PREFS_NAME = "brian_streaming_launcher"
private const val PREF_HIDDEN_APP_IDS = "hidden_app_ids"
private const val PREF_APP_ORDER = "app_order"

private enum class StreamingTarget(val label: String) {
    TCL_TV("📺 TCL TV"),
    THIS_PHONE("📱 This Phone")
}

private data class StreamingAppSpec(
    val id: String,
    val label: String,
    val badge: String,
    val accent: Color,
    val tvDeepLink: String?,
    val packageCandidates: List<String>,
    val nameAliases: List<String>,
    val phoneOnly: Boolean = tvDeepLink == null
)

private data class ResolvedStreamingApp(
    val spec: StreamingAppSpec,
    val installedPackage: String?,
    val launchIntent: Intent?,
    val icon: ImageBitmap?
) {
    val isInstalledOnPhone: Boolean get() = launchIntent != null
}

private val defaultStreamingApps = listOf(
    StreamingAppSpec(
        id = "bbc_iplayer",
        label = "BBC iPlayer",
        badge = "BBC",
        accent = Color(0xFF8C2152),
        tvDeepLink = "https://www.bbc.co.uk/iplayer",
        packageCandidates = listOf("bbc.iplayer.android"),
        nameAliases = listOf("bbc iplayer", "iplayer")
    ),
    StreamingAppSpec(
        id = "itvx",
        label = "ITVX",
        badge = "ITVX",
        accent = Color(0xFF2E5C3B),
        tvDeepLink = "https://www.itv.com",
        packageCandidates = listOf("air.ITVMobilePlayer", "com.itv.itvplayer"),
        nameAliases = listOf("itvx", "itv hub", "itv")
    ),
    StreamingAppSpec(
        id = "channel_4",
        label = "Channel 4",
        badge = "C4",
        accent = Color(0xFF223C54),
        tvDeepLink = "https://www.channel4.com",
        packageCandidates = listOf("com.channel4.ondemand"),
        nameAliases = listOf("channel 4", "all 4", "4od")
    ),
    StreamingAppSpec(
        id = "channel_5",
        label = "5",
        badge = "5",
        accent = Color(0xFF3E2D6B),
        tvDeepLink = "https://www.channel5.com",
        packageCandidates = listOf("com.mobileiq.demand5", "com.channel5.my5"),
        nameAliases = listOf("5", "my5", "channel 5", "demand 5")
    ),
    StreamingAppSpec(
        id = "pluto_tv",
        label = "Pluto TV",
        badge = "Pluto",
        accent = Color(0xFF1F2B47),
        tvDeepLink = "https://pluto.tv",
        packageCandidates = listOf("tv.pluto.android"),
        nameAliases = listOf("pluto tv", "pluto")
    ),
    StreamingAppSpec(
        id = "blaze",
        label = "Blaze",
        badge = "Blaze",
        accent = Color(0xFF9E3B16),
        tvDeepLink = "https://blaze.tv",
        packageCandidates = listOf(
            "uk.co.blaze.android",
            "com.aetn.blaze.uk",
            "com.hearst.blaze",
            "com.blaze.tv"
        ),
        nameAliases = listOf("blaze", "blaze tv", "blaze uk")
    ),
    StreamingAppSpec(
        id = "plex",
        label = "Plex",
        badge = "Plex",
        accent = Color(0xFF9C6B14),
        tvDeepLink = "plex://",
        packageCandidates = listOf("com.plexapp.android"),
        nameAliases = listOf("plex")
    ),
    StreamingAppSpec(
        id = "rakuten_tv",
        label = "Rakuten TV",
        badge = "RTV",
        accent = Color(0xFF8C6F17),
        tvDeepLink = "https://www.rakuten.tv",
        packageCandidates = listOf("tv.wuaki.apptv", "com.rakuten.tv", "tv.rakuten.android"),
        nameAliases = listOf("rakuten tv", "rakuten")
    ),
    StreamingAppSpec(
        id = "discovery_plus",
        label = "discovery+",
        badge = "d+",
        accent = Color(0xFF1E4D8C),
        tvDeepLink = "https://www.discoveryplus.com",
        packageCandidates = listOf(
            "com.discovery.discoveryplus.mobile",
            "com.wbd.stream",
            "com.discovery.dplay"
        ),
        nameAliases = listOf("discovery+", "discovery plus", "discovery")
    ),
    StreamingAppSpec(
        id = "docplay",
        label = "DocPlay",
        badge = "DocP",
        accent = Color(0xFF264B5E),
        tvDeepLink = "https://www.docplay.com",
        packageCandidates = listOf("com.docplay.android", "com.madman.docplay", "tv.docplay.android"),
        nameAliases = listOf("docplay", "doc play")
    ),
    StreamingAppSpec(
        id = "paramount_plus",
        label = "Paramount+",
        badge = "P+",
        accent = Color(0xFF19457A),
        tvDeepLink = "https://www.paramountplus.com",
        packageCandidates = listOf("com.cbs.ca", "com.cbs.app", "com.paramount.plus"),
        nameAliases = listOf("paramount+", "paramount plus", "paramount")
    ),
    StreamingAppSpec(
        id = "prime_video",
        label = "Prime Video",
        badge = "Prime",
        accent = Color(0xFF1A5E7A),
        tvDeepLink = "https://app.primevideo.com",
        packageCandidates = listOf(
            "com.amazon.avod.thirdpartyclient",
            "com.amazon.amazonvideo.livingroom"
        ),
        nameAliases = listOf("prime video", "amazon prime video")
    ),
    StreamingAppSpec(
        id = "netflix",
        label = "Netflix",
        badge = "N",
        accent = Color(0xFF8E1B1B),
        tvDeepLink = "https://www.netflix.com",
        packageCandidates = listOf("com.netflix.mediaclient", "com.netflix.ninja"),
        nameAliases = listOf("netflix")
    ),
    StreamingAppSpec(
        id = "google_tv",
        label = "Google TV",
        badge = "GTV",
        accent = Color(0xFF28578A),
        tvDeepLink = "https://tv.google.com",
        packageCandidates = listOf("com.google.android.videos"),
        nameAliases = listOf("google tv", "google play movies")
    ),
    StreamingAppSpec(
        id = "tubi",
        label = "Tubi",
        badge = "Tubi",
        accent = Color(0xFF6D2275),
        tvDeepLink = "https://tubitv.com",
        packageCandidates = listOf("com.tubitv"),
        nameAliases = listOf("tubi", "tubi tv")
    ),
    StreamingAppSpec(
        id = "freeview",
        label = "Freeview",
        badge = "FV",
        accent = Color(0xFFB3263A),
        tvDeepLink = null,
        packageCandidates = listOf("uk.co.freeview.explore", "uk.co.freeview.android"),
        nameAliases = listOf("freeview", "freeview play"),
        phoneOnly = true
    ),
    StreamingAppSpec(
        id = "red_bull_tv",
        label = "Red Bull TV",
        badge = "RB",
        accent = Color(0xFF8A1C3A),
        tvDeepLink = "https://www.redbull.com/tv",
        packageCandidates = listOf("com.nousguide.android.rbtv"),
        nameAliases = listOf("red bull tv", "red bull")
    ),
    StreamingAppSpec(
        id = "imdb",
        label = "IMDb",
        badge = "IMDb",
        accent = Color(0xFF9C7A14),
        tvDeepLink = null,
        packageCandidates = listOf("com.imdb.mobile"),
        nameAliases = listOf("imdb"),
        phoneOnly = true
    ),
    StreamingAppSpec(
        id = "documentaries",
        label = "Documentaries",
        badge = "DOC",
        accent = Color(0xFF2F5E58),
        tvDeepLink = null,
        packageCandidates = listOf(
            "com.curiosity.curiositystream",
            "com.magellantv.app",
            "com.documentaryplus.android"
        ),
        nameAliases = listOf("documentaries", "documentary", "curiosity stream", "curiositystream"),
        phoneOnly = true
    )
)

private fun loadHiddenStreamingIds(context: Context): Set<String> {
    return context
        .getSharedPreferences(STREAMING_PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(PREF_HIDDEN_APP_IDS, emptySet())
        ?.toSet()
        .orEmpty()
}

private fun saveHiddenStreamingIds(context: Context, hiddenIds: Set<String>) {
    context
        .getSharedPreferences(STREAMING_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(PREF_HIDDEN_APP_IDS, hiddenIds.toSet())
        .apply()
}

private fun loadStreamingAppOrder(context: Context): List<String> {
    val defaultIds = defaultStreamingApps.map { it.id }
    val raw = context
        .getSharedPreferences(STREAMING_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(PREF_APP_ORDER, null)
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
    if (raw.isEmpty()) return defaultIds

    val validSet = defaultIds.toSet()
    val ordered = raw.filter { it in validSet }.distinct().toMutableList()
    defaultIds.forEach { id ->
        if (id !in ordered) ordered.add(id)
    }
    return ordered
}

private fun saveStreamingAppOrder(context: Context, orderedIds: List<String>) {
    context
        .getSharedPreferences(STREAMING_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(PREF_APP_ORDER, orderedIds.joinToString(","))
        .apply()
}

private data class InstalledLauncherEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val normalizedLabel: String,
    val resolveInfo: ResolveInfo
)

private fun normalizeAppLabel(raw: String): String =
    raw.lowercase(Locale.UK)
        .replace(Regex("[^a-z0-9+]+"), " ")
        .trim()

private fun drawableToImageBitmap(drawable: Drawable, maxSizePx: Int = 144): ImageBitmap? {
    return try {
        val width = drawable.intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
        val height = drawable.intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private fun resolveAllStreamingApps(context: Context): Map<String, ResolvedStreamingApp> {
    val pm = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val installedEntries = runCatching {
        pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
    }.getOrDefault(emptyList()).mapNotNull { info ->
        val activityInfo = info.activityInfo ?: return@mapNotNull null
        val pkg = activityInfo.packageName ?: return@mapNotNull null
        val rawLabel = runCatching { info.loadLabel(pm)?.toString().orEmpty() }.getOrDefault("")
        InstalledLauncherEntry(
            packageName = pkg,
            activityName = activityInfo.name,
            label = rawLabel,
            normalizedLabel = normalizeAppLabel(rawLabel),
            resolveInfo = info
        )
    }

    val byPackage = installedEntries.associateBy { it.packageName }

    return defaultStreamingApps.associate { spec ->
        val matched = matchInstalledEntry(spec, byPackage, installedEntries)
        if (matched != null) {
            val launchIntent = pm.getLaunchIntentForPackage(matched.packageName)
                ?: Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(matched.packageName, matched.activityName)
            val icon = runCatching {
                drawableToImageBitmap(matched.resolveInfo.loadIcon(pm))
            }.getOrNull()
            spec.id to ResolvedStreamingApp(
                spec = spec,
                installedPackage = matched.packageName,
                launchIntent = launchIntent,
                icon = icon
            )
        } else {
            // Direct fallback lookup in case a declared <package> wasn't returned in queryIntentActivities
            val directPkg = spec.packageCandidates.firstOrNull { pkg ->
                pm.getLaunchIntentForPackage(pkg) != null
            }
            if (directPkg != null) {
                val intent = pm.getLaunchIntentForPackage(directPkg)
                val icon = runCatching {
                    drawableToImageBitmap(pm.getApplicationIcon(directPkg))
                }.getOrNull()
                spec.id to ResolvedStreamingApp(
                    spec = spec,
                    installedPackage = directPkg,
                    launchIntent = intent,
                    icon = icon
                )
            } else {
                spec.id to ResolvedStreamingApp(
                    spec = spec,
                    installedPackage = null,
                    launchIntent = null,
                    icon = null
                )
            }
        }
    }
}

private fun matchInstalledEntry(
    spec: StreamingAppSpec,
    byPackage: Map<String, InstalledLauncherEntry>,
    allEntries: List<InstalledLauncherEntry>
): InstalledLauncherEntry? {
    // 1. Exact package match
    for (pkg in spec.packageCandidates) {
        byPackage[pkg]?.let { return it }
    }

    val normalizedAliases = spec.nameAliases.map(::normalizeAppLabel).filter { it.isNotEmpty() }

    // 2. Exact normalized app label match (safe even for single-char "5")
    for (alias in normalizedAliases) {
        allEntries.firstOrNull { it.normalizedLabel == alias }?.let { return it }
    }

    // 3. Substring label match for longer names (e.g. "Pluto TV", "BBC iPlayer", "Documentaries")
    val longAliases = normalizedAliases.filter { it.length >= 4 }
    for (alias in longAliases) {
        val candidate = allEntries
            .filter { entry ->
                entry.normalizedLabel.contains(alias) ||
                    (alias.length >= 6 && alias.contains(entry.normalizedLabel) && entry.normalizedLabel.length >= 4)
            }
            .minByOrNull { it.normalizedLabel.length }
        if (candidate != null) return candidate
    }

    return null
}

private fun launchStreamingAppOnPhone(context: Context, resolved: ResolvedStreamingApp): Boolean {
    val intent = resolved.launchIntent
    if (intent == null) {
        Toast.makeText(
            context,
            "${resolved.spec.label} is not installed on this phone.",
            Toast.LENGTH_SHORT
        ).show()
        return false
    }
    return try {
        val launchCopy = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchCopy)
        true
    } catch (_: Exception) {
        Toast.makeText(
            context,
            "Could not open ${resolved.spec.label} on this phone.",
            Toast.LENGTH_SHORT
        ).show()
        false
    }
}

@Composable
internal fun StreamingScreen(
    onOpenTvRemote: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var targetName by rememberSaveable { mutableStateOf(StreamingTarget.TCL_TV.name) }
    val target = StreamingTarget.entries.firstOrNull { it.name == targetName } ?: StreamingTarget.TCL_TV

    val resolvedById = remember { resolveAllStreamingApps(context) }
    var orderedIds by remember { mutableStateOf(loadStreamingAppOrder(context)) }
    var hiddenIds by remember { mutableStateOf(loadHiddenStreamingIds(context)) }
    var showManageDialog by remember { mutableStateOf(false) }

    var launchingAppId by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("") }

    val remote = remember { TvRemoteManager.activeRemoteOrDefault(context) }
    val tvState by (remote?.state?.collectAsState()
        ?: remember { mutableStateOf<AndroidTvState>(AndroidTvState.Idle) })
    val tvHost = remote?.device?.host ?: DEFAULT_LIVING_ROOM_IP

    val orderedApps = remember(orderedIds, resolvedById) {
        orderedIds.mapNotNull { resolvedById[it] }
    }
    val visibleApps = remember(orderedApps, hiddenIds) {
        orderedApps.filter { it.spec.id !in hiddenIds }
    }

    fun handleAppTap(app: ResolvedStreamingApp) {
        if (target == StreamingTarget.THIS_PHONE) {
            val opened = launchStreamingAppOnPhone(context, app)
            statusText = if (opened) {
                "Opened ${app.spec.label} on this phone."
            } else {
                "${app.spec.label} is not installed on this phone."
            }
            return
        }

        // TCL TV target selected
        val tvUri = app.spec.tvDeepLink
        if (app.spec.phoneOnly || tvUri.isNullOrBlank()) {
            Toast.makeText(
                context,
                "Opening ${app.spec.label} on phone",
                Toast.LENGTH_SHORT
            ).show()
            val opened = launchStreamingAppOnPhone(context, app)
            statusText = if (opened) {
                "${app.spec.label} is phone-only — opened on this phone."
            } else {
                "${app.spec.label} is phone-only and not installed on this phone."
            }
            return
        }

        if (launchingAppId != null) return
        scope.launch {
            launchingAppId = app.spec.id
            statusText = "Waking TV & launching ${app.spec.label}…"
            try {
                val result = TvRemoteManager.launchOnTv(
                    context = context,
                    uri = tvUri,
                    appLabel = app.spec.label,
                    ensureAwake = true
                )
                statusText = result.getOrElse { it.message ?: "Could not launch ${app.spec.label}." }
                result.onFailure {
                    Toast.makeText(context, statusText, Toast.LENGTH_LONG).show()
                }
            } finally {
                launchingAppId = null
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Top bar: Back, Title, Manage Apps
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("← Back", fontSize = 13.sp)
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Streaming",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${visibleApps.size} apps • ${if (target == StreamingTarget.TCL_TV) "TCL TV" else "This Phone"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = { showManageDialog = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text("Manage", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Target segmented toggle: TCL TV (default) | This Phone
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StreamingTarget.entries.forEach { option ->
                    val isSelected = option == target
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                targetName = option.name
                                statusText = ""
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        border = if (isSelected) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            null
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Compact single-line status strip
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (target == StreamingTarget.TCL_TV) {
                    val dotColor = when (tvState) {
                        is AndroidTvState.Active -> Color(0xFF4CAF50)
                        is AndroidTvState.Connecting,
                        is AndroidTvState.Reconnecting -> Color(0xFFFFB74D)
                        is AndroidTvState.Error,
                        is AndroidTvState.Idle -> if (remote?.isPaired == true) Color(0xFFFFB74D) else Color(0xFFE24C4B)
                    }
                    val defaultTvStatus = when (val st = tvState) {
                        is AndroidTvState.Active -> "Connected to TCL TV ($tvHost)"
                        is AndroidTvState.Connecting -> "Connecting to $tvHost…"
                        is AndroidTvState.Reconnecting -> "Reconnecting to $tvHost (${st.attempt})…"
                        is AndroidTvState.Error -> "TV error: ${st.message}"
                        is AndroidTvState.Idle -> if (remote?.isPaired == true) {
                            "TCL TV ready ($tvHost) — auto-wakes on tap"
                        } else {
                            "TV not paired yet — open Remote"
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = statusText.ifBlank { defaultTvStatus },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TextButton(
                        onClick = onOpenTvRemote,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text("Remote", fontSize = 12.sp)
                    }
                } else {
                    Text(
                        text = statusText.ifBlank { "Tap any app to open directly on this phone." },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Non-scrolling 4-column adaptive grid (fits all 19 apps cleanly on 5 rows)
        if (visibleApps.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "All streaming apps are hidden.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = { showManageDialog = true }) {
                        Text("Manage Apps")
                    }
                }
            }
        } else {
            val columns = 4
            val rows = visibleApps.chunked(columns)
            val minGridRows = 5

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { rowApps ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowApps.forEach { app ->
                            StreamingAppTile(
                                app = app,
                                target = target,
                                isLaunching = launchingAppId == app.spec.id,
                                onClick = { handleAppTap(app) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                        repeat(columns - rowApps.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
                if (rows.size < minGridRows) {
                    repeat(minGridRows - rows.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }

    if (showManageDialog) {
        ManageStreamingAppsDialog(
            orderedApps = orderedApps,
            hiddenIds = hiddenIds,
            onToggleVisibility = { appId, visible ->
                val updated = if (visible) hiddenIds - appId else hiddenIds + appId
                hiddenIds = updated
                saveHiddenStreamingIds(context, updated)
            },
            onMove = { fromIndex, toIndex ->
                if (fromIndex in orderedIds.indices && toIndex in orderedIds.indices) {
                    val mutable = orderedIds.toMutableList()
                    val moved = mutable.removeAt(fromIndex)
                    mutable.add(toIndex, moved)
                    orderedIds = mutable
                    saveStreamingAppOrder(context, mutable)
                }
            },
            onReset = {
                val defaults = defaultStreamingApps.map { it.id }
                orderedIds = defaults
                hiddenIds = emptySet()
                saveStreamingAppOrder(context, defaults)
                saveHiddenStreamingIds(context, emptySet())
            },
            onDismiss = { showManageDialog = false }
        )
    }
}

@Composable
private fun StreamingAppTile(
    app: ResolvedStreamingApp,
    target: StreamingTarget,
    isLaunching: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val showPhoneOnlyHint = target == StreamingTarget.TCL_TV && app.spec.phoneOnly

    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (isLaunching) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (showPhoneOnlyHint) {
                Text(
                    text = "📱",
                    fontSize = 9.sp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 4.dp, end = 5.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (app.icon != null) {
                        Image(
                            bitmap = app.icon,
                            contentDescription = app.spec.label,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(app.spec.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = app.spec.badge,
                                color = Color.White,
                                fontSize = if (app.spec.badge.length >= 4) 11.sp else 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    if (isLaunching) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(5.dp))

                Text(
                    text = app.spec.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ManageStreamingAppsDialog(
    orderedApps: List<ResolvedStreamingApp>,
    hiddenIds: Set<String>,
    onToggleVisibility: (appId: String, visible: Boolean) -> Unit,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Manage Streaming Apps",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Toggle visibility or use ▲ ▼ to reorder your 4-column grid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                ) {
                    itemsIndexed(orderedApps, key = { _, item -> item.spec.id }) { index, app ->
                        val isVisible = app.spec.id !in hiddenIds
                        val subtitle = when {
                            app.spec.phoneOnly && app.isInstalledOnPhone -> "Phone only • Installed"
                            app.spec.phoneOnly -> "Phone only"
                            app.isInstalledOnPhone -> "TCL TV & Phone"
                            else -> "TCL TV deep-link"
                        }

                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (app.icon != null) {
                                    Image(
                                        bitmap = app.icon,
                                        contentDescription = app.spec.label,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(app.spec.accent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = app.spec.badge,
                                            color = Color.White,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = app.spec.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }

                            TextButton(
                                onClick = { onMove(index, index - 1) },
                                enabled = index > 0,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.size(width = 30.dp, height = 32.dp)
                            ) {
                                Text("▲", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = { onMove(index, index + 1) },
                                enabled = index < orderedApps.lastIndex,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.size(width = 30.dp, height = 32.dp)
                            ) {
                                Text("▼", fontSize = 12.sp)
                            }

                            Switch(
                                checked = isVisible,
                                onCheckedChange = { checked ->
                                    onToggleVisibility(app.spec.id, checked)
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onReset) {
                Text("Reset Default")
            }
        }
    )
}
