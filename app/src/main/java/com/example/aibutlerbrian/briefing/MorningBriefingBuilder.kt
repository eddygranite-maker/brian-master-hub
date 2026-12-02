package com.example.aibutlerbrian.briefing

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object MorningBriefingBuilder {
    private const val DEFAULT_LATITUDE = 51.00377
    private const val DEFAULT_LONGITUDE = -0.93453

    fun build(context: Context): String {
        val now = java.time.ZonedDateTime.now()
        val dateText = now.format(
            DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK)
        )
        val timeText = now.format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK))
        val forecast = loadWeather(context)
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val dailyTasks = loadTasks(context, "work_today") +
            loadTasks(context, "personal_tasks")
        val weeklyTasks = loadTasks(context, "work_week")
        val todayTasks = dailyTasks.filter { task ->
            task.dueDate == null || task.dueDate == today
        }
        val yesterdayTasks = dailyTasks.filter { it.dueDate == yesterday }
        val olderTasks = dailyTasks.filter { due ->
            due.dueDate != null && due.dueDate.isBefore(yesterday)
        }
        val appointments = loadTodayAppointments(context)

        return buildString {
            append("Good morning Ed. Today is $dateText, and the time is $timeText. ")
            append(forecast)
            append(' ')

            if (appointments.isNotEmpty()) {
                append("Your appointments today are ${spokenList(appointments)}. ")
            }

            if (todayTasks.isEmpty()) {
                append("You have no daily tasks listed for today. ")
            } else {
                append("Your tasks for today are ${spokenTaskList(todayTasks)}. ")
            }

            if (weeklyTasks.isNotEmpty()) {
                append("Your current weekly tasks are ${spokenTaskList(weeklyTasks)}. ")
            }

            if (yesterdayTasks.isNotEmpty()) {
                append(
                    "Still outstanding from yesterday: " +
                        "${spokenTaskList(yesterdayTasks)}. "
                )
            }

            if (olderTasks.isNotEmpty()) {
                append("You also have older unfinished tasks: ${spokenTaskList(olderTasks)}. ")
            }

            if (yesterdayTasks.isEmpty() && olderTasks.isEmpty()) {
                append("You have no overdue daily tasks. ")
            }

            append("That is your morning briefing.")
        }
    }

    private fun loadWeather(context: Context): String {
        val location = mostRecentLocation(context)
        val latitude = location?.latitude ?: DEFAULT_LATITUDE
        val longitude = location?.longitude ?: DEFAULT_LONGITUDE
        val locationName = if (location == null) "Petersfield" else "your area"
        val endpoint = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$latitude&longitude=$longitude" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min," +
            "precipitation_probability_max&timezone=auto&forecast_days=1"

        return try {
            val connection = URL(endpoint).openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.requestMethod = "GET"

            val response = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()
            val daily = JSONObject(response).getJSONObject("daily")
            val code = daily.getJSONArray("weather_code").getInt(0)
            val high = daily.getJSONArray("temperature_2m_max").getDouble(0).toInt()
            val low = daily.getJSONArray("temperature_2m_min").getDouble(0).toInt()
            val rain = daily.getJSONArray("precipitation_probability_max").getInt(0)

            "The forecast for $locationName is ${describeWeatherCode(code)}, " +
                "with a high of $high and a low of $low degrees Celsius, " +
                "and a $rain percent chance of rain."
        } catch (_: Exception) {
            "I could not retrieve today's weather forecast."
        }
    }

    private fun mostRecentLocation(context: Context): Location? {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }

        return try {
            val manager = context.getSystemService(LocationManager::class.java)
            manager.getProviders(true)
                .mapNotNull { provider -> manager.getLastKnownLocation(provider) }
                .maxByOrNull { location -> location.time }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadTasks(context: Context, storageKey: String): List<BriefingTask> {
        val saved = context
            .getSharedPreferences("ai_brian_lists", Context.MODE_PRIVATE)
            .getString(storageKey, null)
            ?: return emptyList()

        return try {
            val json = JSONArray(saved)
            var needsDateMigration = false
            val tasks = buildList {
                for (index in 0 until json.length()) {
                    val item = json.getJSONObject(index)
                    if (!item.optBoolean("done", false)) {
                        val savedDueDate = item.optString("dueDate")
                            .takeIf { it.isNotBlank() }
                        val dueDate = savedDueDate
                            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                            ?: if (
                                storageKey == "work_today" ||
                                storageKey == "personal_tasks"
                            ) {
                                needsDateMigration = true
                                LocalDate.now()
                            } else {
                                null
                            }
                        add(
                            BriefingTask(
                                text = item.optString("text", "Task"),
                                dueDate = dueDate
                            )
                        )
                        if (savedDueDate == null && dueDate != null) {
                            item.put("dueDate", dueDate.toString())
                        }
                    }
                }
            }
            if (needsDateMigration) {
                context
                    .getSharedPreferences("ai_brian_lists", Context.MODE_PRIVATE)
                    .edit()
                    .putString(storageKey, json.toString())
                    .apply()
            }
            tasks
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadTodayAppointments(context: Context): List<String> {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }

        val zone = ZoneId.systemDefault()
        val startMillis = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
        val endMillis = LocalDate.now().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { builder ->
            ContentUris.appendId(builder, startMillis)
            ContentUris.appendId(builder, endMillis)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY
        )

        return try {
            buildList {
                context.contentResolver.query(
                    uri,
                    projection,
                    null,
                    null,
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { cursor ->
                    val titleIndex = cursor.getColumnIndexOrThrow(
                        CalendarContract.Instances.TITLE
                    )
                    val beginIndex = cursor.getColumnIndexOrThrow(
                        CalendarContract.Instances.BEGIN
                    )
                    val allDayIndex = cursor.getColumnIndexOrThrow(
                        CalendarContract.Instances.ALL_DAY
                    )

                    while (cursor.moveToNext() && size < 8) {
                        val title = cursor.getString(titleIndex)
                            ?.takeIf { it.isNotBlank() }
                            ?: "an appointment"
                        val allDay = cursor.getInt(allDayIndex) == 1
                        if (allDay) {
                            add("$title, all day")
                        } else {
                            val time = Instant.ofEpochMilli(cursor.getLong(beginIndex))
                                .atZone(zone)
                                .format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK))
                            add("$title at $time")
                        }
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun spokenTaskList(tasks: List<BriefingTask>): String {
        val visible = tasks.take(6).map { it.text }
        val remaining = tasks.size - visible.size
        return if (remaining > 0) {
            "${spokenList(visible)}, and $remaining more"
        } else {
            spokenList(visible)
        }
    }

    private fun spokenList(items: List<String>): String = when (items.size) {
        0 -> "none"
        1 -> items.first()
        2 -> "${items[0]} and ${items[1]}"
        else -> items.dropLast(1).joinToString(", ") + ", and " + items.last()
    }

    private fun describeWeatherCode(code: Int): String = when (code) {
        0 -> "clear"
        1 -> "mainly clear"
        2 -> "partly cloudy"
        3 -> "overcast"
        45, 48 -> "foggy"
        51, 53, 55, 56, 57 -> "drizzly"
        61, 63, 65, 66, 67 -> "rainy"
        71, 73, 75, 77 -> "snowy"
        80, 81, 82 -> "showery"
        85, 86 -> "snowy with showers"
        95, 96, 99 -> "stormy"
        else -> "mixed"
    }

    private data class BriefingTask(
        val text: String,
        val dueDate: LocalDate?
    )
}
