package com.example.aibutlerbrian.voice

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.speech.RecognizerIntent
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.aibutlerbrian.home.GoogleHomeController
import com.example.aibutlerbrian.home.HomeCommandResult
import org.json.JSONArray
import org.json.JSONObject
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

class VoiceCommandActivity : ComponentActivity() {
    private var pendingCalendarCommand: CalendarCommand? = null
    private var resumedWakeWord = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startSpeechRecognition()
    }

    @Deprecated("Required for the system speech-recognition activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SPEECH_REQUEST || resultCode != RESULT_OK) {
            finishAndResume()
            return
        }
        val spoken = data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (spoken.isNullOrBlank()) {
            finishAndResume()
            return
        }
        processSpokenCommand(spoken)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == CALENDAR_PERMISSION_REQUEST &&
            grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        ) {
            pendingCalendarCommand?.let { showResult(insertCalendarEvent(this, it)) }
        } else {
            showResult("Calendar permission is needed before Brian can add appointments.")
        }
        pendingCalendarCommand = null
        finishAndResume()
    }

    override fun onDestroy() {
        resumeWakeWord()
        super.onDestroy()
    }

    private fun startSpeechRecognition() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-GB")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "What would you like Brian to do?")
        }
        try {
            startActivityForResult(intent, SPEECH_REQUEST)
        } catch (_: Exception) {
            showResult("Speech recognition is not available on this phone.")
            finishAndResume()
        }
    }

    private fun processSpokenCommand(spoken: String) {
        Log.d(BrianVoiceCommandRouter.TAG, "VoiceCommandActivity received: '$spoken'")

        if (BrianVoiceCommandRouter.matchIntent(spoken) != null) {
            lifecycleScope.launch {
                val routed = BrianVoiceCommandRouter.route(this@VoiceCommandActivity, spoken)
                if (routed != null) {
                    showResult(routed.message)
                }
                finishAndResume()
            }
            return
        }

        parseShoppingCommand(spoken)?.let { command ->
            val count = addShoppingItems(this, command)
            val result = if (count == 1) {
                "${command.items.first()} added to ${command.listLabel}."
            } else {
                "$count items added to ${command.listLabel}."
            }
            showResult(result)
            finishAndResume()
            return
        }

        parseGoogleHomeCommand(spoken)?.let { command ->
            lifecycleScope.launch {
                val result = GoogleHomeController.setOnOff(
                    context = this@VoiceCommandActivity,
                    requestedDeviceName = command.device,
                    turnOn = command.turnOn,
                )
                val message = when (result) {
                    is HomeCommandResult.Completed -> result.message
                    is HomeCommandResult.NotLinked -> result.message
                    is HomeCommandResult.DeviceNotFound -> {
                        val available = result.availableNames.joinToString()
                        if (available.isBlank()) {
                            "I could not find ${result.requestedName} in Google Home."
                        } else {
                            "I could not find ${result.requestedName}. Available devices include: $available."
                        }
                    }
                    is HomeCommandResult.Unsupported -> result.message
                    is HomeCommandResult.Failed -> result.message
                }
                showResult(message)
                finishAndResume()
            }
            return
        }

        val calendarCommand = parseCalendarCommand(spoken)
        if (calendarCommand == null) {
            showResult("I heard: “$spoken”. I could not match that request yet.")
            finishAndResume()
            return
        }

        val hasPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.WRITE_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            showResult(insertCalendarEvent(this, calendarCommand))
            finishAndResume()
        } else {
            pendingCalendarCommand = calendarCommand
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
                CALENDAR_PERMISSION_REQUEST,
            )
        }
    }

    private fun showResult(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun finishAndResume() {
        resumeWakeWord()
        finish()
    }

    private fun resumeWakeWord() {
        if (resumedWakeWord) return
        resumedWakeWord = true
        ContextCompat.startForegroundService(
            this,
            Intent(this, BrianWakeWordService::class.java).setAction(
                BrianWakeWordService.ACTION_RESUME
            ),
        )
    }

    companion object {
        private const val SPEECH_REQUEST = 2001
        private const val CALENDAR_PERMISSION_REQUEST = 2002
    }
}

private data class CalendarCommand(val title: String, val start: LocalDateTime)

private data class ShoppingCommand(
    val items: List<String>,
    val storageKey: String,
    val listLabel: String,
)

private data class GoogleHomeCommand(
    val device: String,
    val turnOn: Boolean,
)

private val googleHomeActionFirstPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?(?:turn|switch)\s+(on|off)\s+(?:the\s+)?(.+?)(?:\s+please)?[.!]?\s*$"""
)

private val googleHomeDeviceFirstPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?(?:turn|switch)\s+(?:the\s+)?(.+?)\s+(on|off)(?:\s+please)?[.!]?\s*$"""
)

private fun parseGoogleHomeCommand(spoken: String): GoogleHomeCommand? {
    googleHomeActionFirstPattern.matchEntire(spoken.trim())?.let { match ->
        val device = match.groupValues[2].trim()
        if (device.isNotBlank()) {
            return GoogleHomeCommand(
                device = device,
                turnOn = match.groupValues[1].equals("on", ignoreCase = true),
            )
        }
    }
    googleHomeDeviceFirstPattern.matchEntire(spoken.trim())?.let { match ->
        val device = match.groupValues[1].trim()
        if (device.isNotBlank()) {
            return GoogleHomeCommand(
                device = device,
                turnOn = match.groupValues[2].equals("on", ignoreCase = true),
            )
        }
    }
    return null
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
    val isGeneral = match.groupValues[2].lowercase(Locale.UK) == "general"
    return ShoppingCommand(
        items = items,
        storageKey = if (isGeneral) "general_shopping" else "food_shopping",
        listLabel = if (isGeneral) "General Shopping" else "Food Shopping",
    )
}

private fun addShoppingItems(context: Context, command: ShoppingCommand): Int {
    val preferences = context.getSharedPreferences("ai_brian_lists", Context.MODE_PRIVATE)
    val saved = preferences.getString(command.storageKey, null)
    val array = try {
        if (saved == null) JSONArray() else JSONArray(saved)
    } catch (_: Exception) {
        JSONArray()
    }
    val firstId = System.nanoTime()
    command.items.forEachIndexed { index, text ->
        array.put(
            JSONObject()
                .put("id", firstId + index)
                .put("text", text)
                .put("partDone", false)
                .put("done", false)
        )
    }
    preferences.edit().putString(command.storageKey, array.toString()).apply()
    return command.items.size
}

private val calendarTimeFirstPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?add\s+(?:(?:the|a)\s+)?(.+?)\s+at\s+(\d{1,2})(?:(?::|\.)(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?\s+on\s+(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]+)(?:\s+(\d{4}))?(?:\s+please)?\s*$"""
)

private val calendarDateFirstPattern = Regex(
    """(?i)^\s*(?:(?:hey\s+)?brian[,\s]+)?(?:please\s+)?add\s+(?:(?:the|a)\s+)?(.+?)\s+on\s+(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?([a-z]+)(?:\s+(\d{4}))?\s+(?:(?:at|for)\s+)?(\d{1,2})(?:(?::|\.)(\d{2}))?\s*(a\.?m\.?|p\.?m\.?)?(?:\s+please)?\s*$"""
)

private fun parseCalendarCommand(spoken: String): CalendarCommand? {
    val cleaned = spoken.replace(",", "").replace(Regex("\\s+"), " ").trim()
    calendarTimeFirstPattern.matchEntire(cleaned)?.let { match ->
        return createCalendarCommand(
            match.groupValues[1], match.groupValues[2], match.groupValues[3],
            match.groupValues[4], match.groupValues[5], match.groupValues[6],
            match.groupValues[7],
        )
    }
    calendarDateFirstPattern.matchEntire(cleaned)?.let { match ->
        return createCalendarCommand(
            match.groupValues[1], match.groupValues[5], match.groupValues[6],
            match.groupValues[7], match.groupValues[2], match.groupValues[3],
            match.groupValues[4],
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
    yearText: String,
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
    return try {
        var start = LocalDateTime.of(suppliedYear ?: now.year, month, day, hour, minute)
        if (suppliedYear == null && !start.isAfter(now)) start = start.plusYears(1)
        CalendarCommand(title, start)
    } catch (_: DateTimeException) {
        null
    }
}

private fun parseMonth(value: String): Int? = when (value.lowercase(Locale.UK).take(3)) {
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

private fun insertCalendarEvent(context: Context, command: CalendarCommand): String {
    val calendarId = findWritableCalendarId(context)
        ?: return "No writable calendar was found on this phone."
    return try {
        val zone = ZoneId.systemDefault()
        val start = command.start.atZone(zone).toInstant().toEpochMilli()
        val eventUri = context.contentResolver.insert(
            CalendarContract.Events.CONTENT_URI,
            ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, command.title)
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, start + 60 * 60 * 1000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                put(CalendarContract.Events.HAS_ALARM, 1)
            },
        ) ?: return "Brian could not add the appointment."
        val eventId = ContentUris.parseId(eventUri)
        context.contentResolver.insert(
            CalendarContract.Reminders.CONTENT_URI,
            ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, 30)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            },
        )
        val date = command.start.format(
            DateTimeFormatter.ofPattern("HH:mm 'on' d MMMM yyyy", Locale.UK)
        )
        "${command.title} added for $date."
    } catch (_: Exception) {
        "Brian could not add the appointment."
    }
}

private fun findWritableCalendarId(context: Context): Long? {
    val projection = arrayOf(
        CalendarContract.Calendars._ID,
        CalendarContract.Calendars.IS_PRIMARY,
        CalendarContract.Calendars.ACCOUNT_TYPE,
    )
    val selection = "${CalendarContract.Calendars.VISIBLE}=1 AND " +
        "${CalendarContract.Calendars.SYNC_EVENTS}=1 AND " +
        "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL}>=?"
    val arguments = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
    var fallback: Long? = null
    var primary: Long? = null
    var googlePrimary: Long? = null
    context.contentResolver.query(
        CalendarContract.Calendars.CONTENT_URI,
        projection,
        selection,
        arguments,
        null,
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
        val primaryColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)
        val accountColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_TYPE)
        while (cursor.moveToNext()) {
            val id = cursor.getLong(idColumn)
            val isPrimary = cursor.getInt(primaryColumn) == 1
            val accountType = cursor.getString(accountColumn)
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
