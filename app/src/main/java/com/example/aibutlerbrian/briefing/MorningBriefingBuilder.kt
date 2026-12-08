package com.example.aibutlerbrian.briefing

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.aibutlerbrian.voice.LiveVoicePrefs
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class WeatherForecast(
    val locationName: String,
    val currentTempC: Int?,
    val highTempC: Int,
    val lowTempC: Int,
    val rainChancePercent: Int,
    val condition: String,
)

data class BriefingData(
    val dateText: String,
    val timeText: String,
    val weather: WeatherForecast?,
    val appointments: List<String>,
    val todayTasks: List<String>,
    val weeklyTasks: List<String>,
    val overdueTasks: List<String>,
)

object MorningBriefingBuilder {
    private const val TAG = "BrianMorningBriefing"
    private const val GEMINI_GENERATE_BASE =
        "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    fun build(context: Context): String {
        val appContext = context.applicationContext
        val config = MorningBriefingScheduler.loadConfig(appContext)
        val now = ZonedDateTime.now()
        val dateText = now.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.UK))
        val timeText = now.format(DateTimeFormatter.ofPattern("h:mm a", Locale.UK))

        val weather = loadWeather(config)
        val today = LocalDate.now()
        val dailyTasks = loadTasks(appContext, "work_today") +
            loadTasks(appContext, "personal_tasks")
        val weeklyTasks = loadTasks(appContext, "work_week")

        val todayTasks = dailyTasks
            .filter { task -> task.dueDate == null || task.dueDate == today }
            .map { it.text }
        val overdueTasks = dailyTasks
            .filter { task -> task.dueDate != null && task.dueDate.isBefore(today) }
            .map { it.text }
        val appointments = (loadTodayAppointments(appContext) + loadSavedScheduleReminders(appContext))
            .distinct()

        val data = BriefingData(
            dateText = dateText,
            timeText = timeText,
            weather = weather,
            appointments = appointments,
            todayTasks = todayTasks,
            weeklyTasks = weeklyTasks.map { it.text },
            overdueTasks = overdueTasks,
        )

        val apiKey = LiveVoicePrefs.load(appContext).apiKey
        if (apiKey.isNotBlank()) {
            val generated = generateWithGemini(apiKey, data)
            if (!generated.isNullOrBlank()) {
                return generated
            }
        }

        return buildFallbackScript(data)
    }

    private fun loadWeather(config: MorningBriefingConfig): WeatherForecast? {
        val endpoint = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=%.5f&longitude=%.5f" +
                "&current=temperature_2m,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&timezone=auto&forecast_days=1",
            config.latitude,
            config.longitude,
        )

        return try {
            val request = Request.Builder().url(endpoint).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Open-Meteo returned HTTP ${response.code}")
                    return null
                }
                val body = response.body?.string().orEmpty()
                parseOpenMeteoResponse(body, config.locationName)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Open-Meteo weather fetch failed: ${e.message}")
            null
        }
    }

    private fun generateWithGemini(apiKey: String, data: BriefingData): String? {
        return try {
            val prompt = buildGeminiPrompt(data)
            val bodyJson = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt)),
                        )
                    ),
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.6)
                        .put("maxOutputTokens", 260),
                )

            val url = GEMINI_GENERATE_BASE + "?key=" + Uri.encode(apiKey)
            val request = Request.Builder()
                .url(url)
                .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Gemini morning briefing HTTP ${response.code}")
                    return null
                }
                val raw = response.body?.string().orEmpty()
                extractGeminiText(raw)?.let(::sanitizeForSpeech)?.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gemini morning briefing failed, using local fallback: ${e.message}")
            null
        }
    }

    // ---- Pure helpers (unit-tested on JVM) ----

    internal fun parseOpenMeteoResponse(rawJson: String, locationName: String): WeatherForecast? {
        return try {
            val root = JSONObject(rawJson)
            val daily = root.optJSONObject("daily") ?: return null
            val dailyCodes = daily.optJSONArray("weather_code") ?: return null
            val highs = daily.optJSONArray("temperature_2m_max") ?: return null
            val lows = daily.optJSONArray("temperature_2m_min") ?: return null
            val rains = daily.optJSONArray("precipitation_probability_max")

            val currentObj = root.optJSONObject("current")
            val currentTemp = if (currentObj != null && currentObj.has("temperature_2m") && !currentObj.isNull("temperature_2m")) {
                currentObj.optDouble("temperature_2m").roundToInt()
            } else {
                null
            }
            val currentCode = if (currentObj != null && currentObj.has("weather_code") && !currentObj.isNull("weather_code")) {
                currentObj.optInt("weather_code")
            } else {
                dailyCodes.optInt(0, -1)
            }

            WeatherForecast(
                locationName = locationName.trim().ifBlank { MorningBriefingScheduler.DEFAULT_LOCATION_NAME },
                currentTempC = currentTemp,
                highTempC = highs.optDouble(0).roundToInt(),
                lowTempC = lows.optDouble(0).roundToInt(),
                rainChancePercent = rains?.optInt(0, 0)?.coerceIn(0, 100) ?: 0,
                condition = describeWeatherCode(currentCode),
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun buildCoatAdvice(weather: WeatherForecast): String = when {
        weather.rainChancePercent >= 50 && weather.highTempC <= 13 ->
            "You will definitely want a warm waterproof coat or umbrella today."
        weather.rainChancePercent >= 45 ->
            "Take a light raincoat or umbrella just in case."
        weather.highTempC <= 11 ->
            "It is on the chilly side, so grab a warm coat before heading out."
        weather.highTempC <= 16 ->
            "A light jacket or jumper should do nicely today."
        else ->
            "No heavy coat needed today."
    }

    internal fun buildGeminiPrompt(data: BriefingData): String = buildString {
        append(
            "You are Brian, Ed's calm, witty British personal butler. " +
                "Write a crisp, natural spoken morning briefing lasting about 25 to 35 seconds (roughly 65 to 95 words). " +
                "Output ONLY plain spoken sentences — no markdown, no bullet points, no emojis, no stage directions. " +
                "Include: a warm morning greeting, today's weather summary with brief coat/umbrella advice, " +
                "today's appointments/tasks/reminders, and a brief butler sign-off.\n\n"
        )
        append("Date & time: ${data.dateText}, ${data.timeText}\n")
        val w = data.weather
        if (w != null) {
            val curr = w.currentTempC?.let { "currently ${it}°C, " }.orEmpty()
            append(
                "Weather (${w.locationName}): ${w.condition}, ${curr}high ${w.highTempC}°C, low ${w.lowTempC}°C, " +
                    "rain chance ${w.rainChancePercent}%. Coat note: ${buildCoatAdvice(w)}\n"
            )
        } else {
            append("Weather: unavailable right now.\n")
        }
        append(
            "Today's calendar appointments: " +
                if (data.appointments.isEmpty()) "none\n" else "${data.appointments.take(5).joinToString("; ")}\n"
        )
        append(
            "Today's tasks & reminders: " +
                if (data.todayTasks.isEmpty()) "none\n" else "${data.todayTasks.take(6).joinToString("; ")}\n"
        )
        if (data.overdueTasks.isNotEmpty()) {
            append("Overdue tasks: ${data.overdueTasks.take(4).joinToString("; ")}\n")
        }
        if (data.weeklyTasks.isNotEmpty()) {
            append("This week's tasks: ${data.weeklyTasks.take(4).joinToString("; ")}\n")
        }
    }

    internal fun extractGeminiText(rawJson: String): String? {
        return try {
            val root = JSONObject(rawJson)
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            val combined = buildString {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val text = part.optString("text")
                    if (text.isNotBlank()) {
                        if (isNotEmpty()) append(' ')
                        append(text.trim())
                    }
                }
            }
            combined.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun sanitizeForSpeech(raw: String): String = raw
        .replace(Regex("[*_`#]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    internal fun buildFallbackScript(data: BriefingData): String = buildString {
        append("Good morning Ed. Today is ${data.dateText}. ")

        val w = data.weather
        if (w != null) {
            val currPart = w.currentTempC?.let { "currently $it degrees, " }.orEmpty()
            append(
                "In ${w.locationName}, it is ${w.condition}, ${currPart}with a high of ${w.highTempC} " +
                    "and a low of ${w.lowTempC} degrees Celsius, and a ${w.rainChancePercent} percent chance of rain. "
            )
            append(buildCoatAdvice(w))
            append(' ')
        } else {
            append("I could not fetch today's weather forecast just now. ")
        }

        if (data.appointments.isNotEmpty()) {
            append("On your calendar today: ${spokenList(data.appointments.take(5))}. ")
        }

        if (data.todayTasks.isNotEmpty()) {
            append("Your tasks for today are ${spokenItemList(data.todayTasks)}. ")
        } else if (data.appointments.isEmpty()) {
            append("Your schedule is clear for today. ")
        }

        if (data.overdueTasks.isNotEmpty()) {
            append("Still outstanding: ${spokenItemList(data.overdueTasks)}. ")
        }

        if (data.weeklyTasks.isNotEmpty()) {
            append("On your list for this week: ${spokenItemList(data.weeklyTasks)}. ")
        }

        append("Have a Splendid day, sir.")
    }.replace("Splendid", "splendid")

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
                                dueDate = dueDate,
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

    private fun loadSavedScheduleReminders(context: Context): List<String> {
        val raw = context
            .getSharedPreferences("ai_brian_appointments", Context.MODE_PRIVATE)
            .getString("saved_appointments", null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    if (size >= 5) break
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val whenText = obj.optString("whenText").trim()
                    if (title.isNotEmpty()) {
                        add(if (whenText.isNotEmpty()) "$title ($whenText)" else title)
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadTodayAppointments(context: Context): List<String> {
        if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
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
            CalendarContract.Instances.ALL_DAY,
        )

        return try {
            buildList {
                context.contentResolver.query(
                    uri,
                    projection,
                    null,
                    null,
                    "${CalendarContract.Instances.BEGIN} ASC",
                )?.use { cursor ->
                    val titleIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                    val beginIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                    val allDayIndex = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)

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

    private fun spokenItemList(items: List<String>): String {
        val visible = items.take(5)
        val remaining = items.size - visible.size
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

    internal fun describeWeatherCode(code: Int): String = when (code) {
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
        val dueDate: LocalDate?,
    )
}
