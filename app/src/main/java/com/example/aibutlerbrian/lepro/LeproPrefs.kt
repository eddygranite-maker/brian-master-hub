package com.example.aibutlerbrian.lepro

import android.content.Context
import com.example.aibutlerbrian.BuildConfig
import com.example.aibutlerbrian.tuya.LightingRoom
import org.json.JSONObject
import java.util.Locale

data class LeproCredentials(
    val email: String = "",
    val password: String = ""
) {
    val isConfigured: Boolean
        get() = email.isNotBlank() && password.isNotBlank()
}

data class LeproCachedSession(
    val email: String,
    val token: String,
    val secret: String,
    val uid: String,
    val apiHost: String,
    val expiresAtMillis: Long
) {
    fun isValidFor(email: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        return this.email.equals(email.trim(), ignoreCase = true) &&
            token.isNotBlank() &&
            nowMillis < (expiresAtMillis - TOKEN_EXPIRY_BUFFER_MILLIS)
    }

    companion object {
        private const val TOKEN_EXPIRY_BUFFER_MILLIS = 120_000L
    }
}

data class LeproMqttProfile(
    val host: String,
    val port: Int,
    val rootCaPem: String,
    val clientCertPem: String,
    val clientKeyPem: String = ""
) {
    val isComplete: Boolean
        get() = host.isNotBlank() && port > 0 && rootCaPem.isNotBlank() && clientCertPem.isNotBlank()
}

object LeproPrefs {
    private const val PREFS_NAME = "ai_brian_lepro_lighting"
    private const val KEY_EMAIL = "email"
    private const val KEY_PASSWORD = "password"
    private const val KEY_PACKAGE_NAME = "lepro_package_name"
    private const val KEY_ROOM_ASSIGNMENTS = "room_assignments"

    private const val KEY_SESSION_EMAIL = "session_email"
    private const val KEY_TOKEN = "token"
    private const val KEY_SECRET = "secret"
    private const val KEY_UID = "uid"
    private const val KEY_API_HOST = "api_host"
    private const val KEY_TOKEN_EXPIRES_AT = "token_expires_at"

    private const val KEY_MQTT_EMAIL = "mqtt_email"
    private const val KEY_MQTT_HOST = "mqtt_host"
    private const val KEY_MQTT_PORT = "mqtt_port"
    private const val KEY_MQTT_ROOT_CA = "mqtt_root_ca"
    private const val KEY_MQTT_CLIENT_CERT = "mqtt_client_cert"
    private const val KEY_MQTT_CLIENT_KEY = "mqtt_client_key"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    internal fun resolveWithFallback(stored: String?, buildConfigDefault: String): String =
        stored?.trim()?.takeIf { it.isNotEmpty() } ?: buildConfigDefault.trim()

    fun loadLaunchPackageName(context: Context): String {
        return resolveWithFallback(
            prefs(context).getString(KEY_PACKAGE_NAME, null),
            BuildConfig.LEPRO_PACKAGE_NAME,
        )
    }

    fun seedDefaultsIfEmpty(context: Context): String {
        val sp = prefs(context)
        val storedPkg = sp.getString(KEY_PACKAGE_NAME, null)?.trim().orEmpty()
        if (storedPkg.isEmpty() && BuildConfig.LEPRO_PACKAGE_NAME.isNotBlank()) {
            sp.edit().putString(KEY_PACKAGE_NAME, BuildConfig.LEPRO_PACKAGE_NAME.trim()).apply()
        }
        return loadLaunchPackageName(context)
    }

    fun saveLaunchPackageName(context: Context, packageName: String): String {
        val cleaned = packageName.trim()
        val editor = prefs(context).edit()
        if (cleaned.isEmpty()) {
            editor.remove(KEY_PACKAGE_NAME)
        } else {
            editor.putString(KEY_PACKAGE_NAME, cleaned)
        }
        editor.apply()
        return cleaned.ifBlank { BuildConfig.LEPRO_PACKAGE_NAME.trim() }
    }

    fun loadCredentials(context: Context): LeproCredentials {
        val sp = prefs(context)
        return LeproCredentials(
            email = sp.getString(KEY_EMAIL, "").orEmpty().trim(),
            password = sp.getString(KEY_PASSWORD, "").orEmpty()
        )
    }

    fun saveCredentials(
        context: Context,
        email: String,
        password: String
    ): LeproCredentials {
        val existing = loadCredentials(context)
        val cleaned = LeproCredentials(
            email = email.trim(),
            password = password
        )
        val editor = prefs(context).edit()
            .putString(KEY_EMAIL, cleaned.email)
            .putString(KEY_PASSWORD, cleaned.password)

        // Only clear cached token/MQTT profile if the email or password actually changed
        // so repeated saves don't trigger Lepro's login rate limit.
        if (!existing.email.equals(cleaned.email, ignoreCase = true) || existing.password != cleaned.password) {
            editor
                .remove(KEY_SESSION_EMAIL)
                .remove(KEY_TOKEN)
                .remove(KEY_SECRET)
                .remove(KEY_UID)
                .remove(KEY_TOKEN_EXPIRES_AT)
                .remove(KEY_MQTT_EMAIL)
                .remove(KEY_MQTT_HOST)
                .remove(KEY_MQTT_PORT)
                .remove(KEY_MQTT_ROOT_CA)
                .remove(KEY_MQTT_CLIENT_CERT)
                .remove(KEY_MQTT_CLIENT_KEY)
        }
        editor.apply()
        return cleaned
    }

    fun loadCachedSession(context: Context): LeproCachedSession? {
        val sp = prefs(context)
        val token = sp.getString(KEY_TOKEN, "").orEmpty().trim()
        if (token.isEmpty()) return null
        return LeproCachedSession(
            email = sp.getString(KEY_SESSION_EMAIL, "").orEmpty().trim(),
            token = token,
            secret = sp.getString(KEY_SECRET, "").orEmpty().trim(),
            uid = sp.getString(KEY_UID, "").orEmpty().trim(),
            apiHost = sp.getString(KEY_API_HOST, "").orEmpty().trim()
                .ifBlank { LeproCloudClient.DEFAULT_HOST },
            expiresAtMillis = sp.getLong(KEY_TOKEN_EXPIRES_AT, 0L)
        )
    }

    fun saveCachedSession(context: Context, session: LeproCachedSession) {
        prefs(context).edit()
            .putString(KEY_SESSION_EMAIL, session.email.trim())
            .putString(KEY_TOKEN, session.token)
            .putString(KEY_SECRET, session.secret)
            .putString(KEY_UID, session.uid)
            .putString(KEY_API_HOST, session.apiHost)
            .putLong(KEY_TOKEN_EXPIRES_AT, session.expiresAtMillis)
            .apply()
    }

    fun clearCachedSession(context: Context) {
        prefs(context).edit()
            .remove(KEY_SESSION_EMAIL)
            .remove(KEY_TOKEN)
            .remove(KEY_SECRET)
            .remove(KEY_UID)
            .remove(KEY_TOKEN_EXPIRES_AT)
            .apply()
    }

    fun loadCachedMqttProfile(context: Context, email: String): LeproMqttProfile? {
        val sp = prefs(context)
        val storedEmail = sp.getString(KEY_MQTT_EMAIL, "").orEmpty().trim()
        if (!storedEmail.equals(email.trim(), ignoreCase = true)) return null
        val profile = LeproMqttProfile(
            host = sp.getString(KEY_MQTT_HOST, "").orEmpty().trim(),
            port = sp.getInt(KEY_MQTT_PORT, 0),
            rootCaPem = sp.getString(KEY_MQTT_ROOT_CA, "").orEmpty(),
            clientCertPem = sp.getString(KEY_MQTT_CLIENT_CERT, "").orEmpty(),
            clientKeyPem = sp.getString(KEY_MQTT_CLIENT_KEY, "").orEmpty()
        )
        return profile.takeIf { it.isComplete }
    }

    fun saveCachedMqttProfile(context: Context, email: String, profile: LeproMqttProfile) {
        prefs(context).edit()
            .putString(KEY_MQTT_EMAIL, email.trim())
            .putString(KEY_MQTT_HOST, profile.host)
            .putInt(KEY_MQTT_PORT, profile.port)
            .putString(KEY_MQTT_ROOT_CA, profile.rootCaPem)
            .putString(KEY_MQTT_CLIENT_CERT, profile.clientCertPem)
            .putString(KEY_MQTT_CLIENT_KEY, profile.clientKeyPem)
            .apply()
    }

    fun clearCachedMqttProfile(context: Context) {
        prefs(context).edit()
            .remove(KEY_MQTT_EMAIL)
            .remove(KEY_MQTT_HOST)
            .remove(KEY_MQTT_PORT)
            .remove(KEY_MQTT_ROOT_CA)
            .remove(KEY_MQTT_CLIENT_CERT)
            .remove(KEY_MQTT_CLIENT_KEY)
            .apply()
    }

    fun bulbAssignmentKey(deviceId: String): String = "lepro:$deviceId"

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
