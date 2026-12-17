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

    fun loadCredentials(context: Context): TuyaCredentials {
        val sp = prefs(context)
        return TuyaCredentials(
            accessId = sp.getString(KEY_ACCESS_ID, "").orEmpty().trim()
                .ifBlank { BuildConfig.TUYA_ACCESS_ID.trim() },
            accessSecret = sp.getString(KEY_ACCESS_SECRET, "").orEmpty().trim()
                .ifBlank { BuildConfig.TUYA_ACCESS_SECRET.trim() },
            userUid = sp.getString(KEY_USER_UID, "").orEmpty().trim()
                .ifBlank { BuildConfig.TUYA_USER_UID.trim() },
        )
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
