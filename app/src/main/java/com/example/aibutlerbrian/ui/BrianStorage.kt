package com.example.aibutlerbrian.ui

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import androidx.core.content.ContextCompat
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

internal const val LISTS_PREFS_NAME = "ai_brian_lists"
internal const val LINKS_PREFS_NAME = "ai_brian_websites"
internal const val NOTES_PREFS_NAME = "ai_brian_notes"
internal const val APPOINTMENTS_PREFS_NAME = "ai_brian_appointments"

internal data class ChecklistItem(
    val id: Long,
    val text: String,
    val isPartDone: Boolean = false,
    val isDone: Boolean = false,
    val dueDate: String? = null
)

internal data class SavedLink(
    val id: Long = System.nanoTime(),
    val label: String,
    val url: String,
    val packageName: String? = null
)

internal data class SavedAppointment(
    val id: Long,
    val title: String,
    val whenText: String
)

internal data class CalendarCommand(
    val title: String,
    val start: LocalDateTime
)

internal data class CalendarAppointment(
    val eventId: Long,
    val title: String,
    val startMillis: Long,
    val allDay: Boolean,
    val location: String?
)

internal data class ShoppingCommand(
    val items: List<String>,
    val storageKey: String,
    val listLabel: String
)

// ---- Checklists (SharedPreferences: ai_brian_lists) ----

internal fun loadChecklist(
    context: Context,
    storageKey: String
): List<ChecklistItem> {
    val saved = context
        .getSharedPreferences(LISTS_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(storageKey, null)
        ?: return emptyList()

    return try {
        val json = JSONArray(saved)
        var needsDateMigration = false
        val items = buildList {
            for (index in 0 until json.length()) {
                val item = json.getJSONObject(index)
                val savedDueDate = item.optString("dueDate").takeIf { it.isNotBlank() }
                val isDailyTaskList = storageKey == "work_today" || storageKey == "personal_tasks"
                if (savedDueDate == null && isDailyTaskList) {
                    needsDateMigration = true
                }
                add(
                    ChecklistItem(
                        id = item.optLong("id", System.nanoTime() + index),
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

internal fun saveChecklist(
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
        .getSharedPreferences(LISTS_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(storageKey, json.toString())
        .apply()
}

// ---- Notes (SharedPreferences: ai_brian_notes) ----

internal fun loadNote(context: Context, noteKey: String): String =
    context
        .getSharedPreferences(NOTES_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(noteKey, "")
        .orEmpty()

internal fun saveNote(context: Context, noteKey: String, text: String) {
    context
        .getSharedPreferences(NOTES_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(noteKey, text)
        .apply()
}

// ---- Saved Links (SharedPreferences: ai_brian_websites) ----

internal fun loadSavedLinks(context: Context, storageKey: String): List<SavedLink> {
    val saved = context
        .getSharedPreferences(LINKS_PREFS_NAME, Context.MODE_PRIVATE)
        .getString(storageKey, null)
        ?: return emptyList()

    return try {
        val json = JSONArray(saved)
        buildList {
            for (index in 0 until json.length()) {
                val obj = json.getJSONObject(index)
                add(
                    SavedLink(
                        id = obj.optLong("id", System.nanoTime() + index),
                        label = obj.getString("label"),
                        url = obj.optString("url", ""),
                        packageName = obj.optString("packageName").takeIf { it.isNotBlank() }
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun saveSavedLinks(
    context: Context,
    storageKey: String,
    links: List<SavedLink>
) {
    val json = JSONArray()
    links.forEach { link ->
        json.put(
            JSONObject()
                .put("id", link.id)
                .put("label", link.label)
                .put("url", link.url)
                .apply {
                    link.packageName?.let { put("packageName", it) }
                }
        )
    }

    context
        .getSharedPreferences(LINKS_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(storageKey, json.toString())
        .apply()
}

// ---- Saved Appointments (SharedPreferences: ai_brian_appointments) ----

internal fun loadSavedAppointments(context: Context): List<SavedAppointment> {
    val saved = context
        .getSharedPreferences(APPOINTMENTS_PREFS_NAME, Context.MODE_PRIVATE)
        .getString("saved_appointments", null)
        ?: return emptyList()

    return try {
        val json = JSONArray(saved)
        buildList {
            for (index in 0 until json.length()) {
                val obj = json.getJSONObject(index)
                add(
                    SavedAppointment(
                        id = obj.optLong("id", System.nanoTime() + index),
                        title = obj.getString("title"),
                        whenText = obj.optString("whenText", "")
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun saveSavedAppointments(
    context: Context,
    appointments: List<SavedAppointment>
) {
    val json = JSONArray()
    appointments.forEach { appt ->
        json.put(
            JSONObject()
                .put("id", appt.id)
                .put("title", appt.title)
                .put("whenText", appt.whenText)
        )
    }

    context
        .getSharedPreferences(APPOINTMENTS_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString("saved_appointments", json.toString())
        .apply()
}

// ---- App & URL Launchers ----

internal fun normaliseWebsiteAddress(address: String): String {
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

internal fun launchAppByPackage(
    context: Context,
    packageName: String,
    label: String,
    fallbackUrl: String? = null
) {
    val launchIntent = context.packageManager
        .getLaunchIntentForPackage(packageName)
        ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    if (launchIntent != null) {
        try {
            context.startActivity(launchIntent)
            return
        } catch (_: Exception) {
            // Fall through to fallback handling below.
        }
    }

    if (!fallbackUrl.isNullOrBlank()) {
        openUrl(context, fallbackUrl, label)
        return
    }

    Toast.makeText(
        context,
        "$label is not installed on this device.",
        Toast.LENGTH_SHORT
    ).show()
}

internal fun openUrl(context: Context, url: String, label: String) {
    val normalised = normaliseWebsiteAddress(url)
    if (normalised.isEmpty()) return
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(normalised)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open $label", Toast.LENGTH_SHORT).show()
    }
}

internal fun openSavedLink(context: Context, link: SavedLink) {
    val pkg = link.packageName
    if (!pkg.isNullOrBlank()) {
        launchAppByPackage(
            context = context,
            packageName = pkg,
            label = link.label,
            fallbackUrl = link.url.takeIf { it.isNotBlank() }
        )
    } else if (link.url.isNotBlank()) {
        openUrl(context, link.url, link.label)
    }
}

// ---- Voice Command & Calendar Helpers ----

private val shoppingCommandPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?(?:add|and|put)\s+(.+?)\s+(?:to|on|in)\s+(?:(?:the|my)\s+)?(?:(food|general|grocery)\s+)?shopping(?:\s+list)?(?:\s+please)?[.!]?\s*$"""
)

internal fun parseShoppingCommand(spoken: String): ShoppingCommand? {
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
        listLabel = if (isGeneral) "General Shop List" else "Food Shop List"
    )
}

internal fun addShoppingItems(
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

internal fun parseCalendarCommand(spoken: String): CalendarCommand? {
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

internal fun insertCalendarEvent(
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
        val primaryIndex = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
        val accountTypeIndex = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)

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

internal fun loadUpcomingAppointments(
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
                val idIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val titleIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val startIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val allDayIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val locationIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)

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

internal fun formatAppointmentTime(appointment: CalendarAppointment): String {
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

internal fun openCalendarAppointment(context: Context, eventId: Long) {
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
