package com.example.aibutlerbrian.tuya

import android.content.Context
import com.example.aibutlerbrian.BuildConfig
import org.json.JSONObject
import java.util.Locale

enum class LightingRoom(val key: String, val label: String) {
    LIVING_ROOM("living_room", "Living Room"),
    BEDROOM("bedroom", "Bedroom");

    fun other(): LightingRoom = when (this) {
        LIVING_ROOM -> BEDROOM
        BEDROOM -> LIVING_ROOM
    }

    companion object {
        fun fromKey(key: String?): LightingRoom? =
            entries.firstOrNull { it.key == key }
    }
}

data class TuyaCredentials(
    val accessId: String = "",
    val accessSecret: String = "",
    val userUid: String = ""
) {
    val isConfigured: Boolean
        get() = accessId.isNotBlank() && accessSecret.isNotBlank() && userUid.isNotBlank()
}

object TuyaPrefs {
    private const val PREFS_NAME = "ai_brian_tuya_lighting"
    private const val KEY_ACCESS_ID = "access_id"
    private const val KEY_ACCESS_SECRET = "access_secret"
    private const val KEY_USER_UID = "user_uid"
    private const val KEY_ROOM_ASSIGNMENTS = "room_assignments"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    internal fun resolveWithFallback(stored: String?, buildConfigDefault: String): String =
        stored?.trim()?.takeIf { it.isNotEmpty() } ?: buildConfigDefault.trim()

    fun loadCredentials(context: Context): TuyaCredentials {
        val sp = prefs(context)
        return TuyaCredentials(
            accessId = resolveWithFallback(sp.getString(KEY_ACCESS_ID, null), BuildConfig.TUYA_ACCESS_ID),
            accessSecret = resolveWithFallback(sp.getString(KEY_ACCESS_SECRET, null), BuildConfig.TUYA_ACCESS_SECRET),
            userUid = resolveWithFallback(sp.getString(KEY_USER_UID, null), BuildConfig.TUYA_USER_UID),
        )
    }

    /**
     * Persists non-blank BuildConfig defaults into SharedPreferences when missing or blank
     * so Tuya credentials are immediately seeded on fresh install before System is opened.
     */
    fun seedDefaultsIfEmpty(context: Context): TuyaCredentials {
        val sp = prefs(context)
        val storedId = sp.getString(KEY_ACCESS_ID, null)?.trim().orEmpty()
        val storedSecret = sp.getString(KEY_ACCESS_SECRET, null)?.trim().orEmpty()
        val storedUid = sp.getString(KEY_USER_UID, null)?.trim().orEmpty()
        val editor = sp.edit()
        var dirty = false
        if (storedId.isEmpty() && BuildConfig.TUYA_ACCESS_ID.isNotBlank()) {
            editor.putString(KEY_ACCESS_ID, BuildConfig.TUYA_ACCESS_ID.trim())
            dirty = true
        }
        if (storedSecret.isEmpty() && BuildConfig.TUYA_ACCESS_SECRET.isNotBlank()) {
            editor.putString(KEY_ACCESS_SECRET, BuildConfig.TUYA_ACCESS_SECRET.trim())
            dirty = true
        }
        if (storedUid.isEmpty() && BuildConfig.TUYA_USER_UID.isNotBlank()) {
            editor.putString(KEY_USER_UID, BuildConfig.TUYA_USER_UID.trim())
            dirty = true
        }
        if (dirty) editor.apply()
        return loadCredentials(context)
    }

    fun saveCredentials(
        context: Context,
        accessId: String,
        accessSecret: String,
        userUid: String
    ): TuyaCredentials {
        val cleaned = TuyaCredentials(
            accessId = accessId.trim(),
            accessSecret = accessSecret.trim(),
            userUid = userUid.trim()
        )
        prefs(context).edit()
            .putString(KEY_ACCESS_ID, cleaned.accessId)
            .putString(KEY_ACCESS_SECRET, cleaned.accessSecret)
            .putString(KEY_USER_UID, cleaned.userUid)
            .apply()
        return cleaned
    }

    fun clearCredentials(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCESS_ID)
            .remove(KEY_ACCESS_SECRET)
            .remove(KEY_USER_UID)
            .apply()
    }

    fun bulbAssignmentKey(deviceId: String): String = "device:$deviceId"

    fun sceneAssignmentKey(sceneId: String): String = "scene:$sceneId"

    fun loadRoomAssignments(context: Context): Map<String, LightingRoom> {
        val raw = prefs(context).getString(KEY_ROOM_ASSIGNMENTS, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    LightingRoom.fromKey(obj.optString(key))?.let { put(key, it) }
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun setRoomAssignment(
        context: Context,
        itemKey: String,
        room: LightingRoom
    ): Map<String, LightingRoom> {
        val updated = loadRoomAssignments(context).toMutableMap()
        updated[itemKey] = room
        val json = JSONObject()
        updated.forEach { (key, value) -> json.put(key, value.key) }
        prefs(context).edit()
            .putString(KEY_ROOM_ASSIGNMENTS, json.toString())
            .apply()
        return updated
    }

    fun resolveRoom(
        assignments: Map<String, LightingRoom>,
        itemKey: String,
        itemName: String
    ): LightingRoom {
        assignments[itemKey]?.let { return it }
        val lower = itemName.lowercase(Locale.UK)
        return if (lower.contains("bed")) {
            LightingRoom.BEDROOM
        } else {
            LightingRoom.LIVING_ROOM
        }
    }
}
