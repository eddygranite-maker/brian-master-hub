package com.example.aibutlerbrian.tuya

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.roundToInt

class TuyaApiException(
    val code: Int?,
    val tuyaMessage: String?,
    val endpoint: String,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

data class TuyaStatusItem(
    val code: String,
    val value: Any?
)

data class TuyaCommand(
    val code: String,
    val value: Any
)

data class TuyaDevice(
    val id: String,
    val name: String,
    val category: String,
    val productName: String,
    val online: Boolean,
    val status: List<TuyaStatusItem>
) {
    val switchCode: String?
        get() {
            val codes = status.map { it.code }.toSet()
            return when {
                "switch_led" in codes -> "switch_led"
                "switch_1" in codes -> "switch_1"
                "switch" in codes -> "switch"
                else -> status.firstOrNull {
                    it.code.startsWith("switch") && it.value is Boolean
                }?.code ?: if (category in LIGHT_CATEGORIES) "switch_led" else null
            }
        }

    val isOn: Boolean
        get() {
            val code = switchCode ?: return false
            val raw = status.firstOrNull { it.code == code }?.value
            return when (raw) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) || raw == "1"
                else -> false
            }
        }

    val brightnessCode: String?
        get() {
            val codes = status.map { it.code }.toSet()
            return when {
                "bright_value_v2" in codes -> "bright_value_v2"
                "bright_value" in codes -> "bright_value"
                else -> null
            }
        }

    val brightnessRaw: Int?
        get() {
            val code = brightnessCode ?: return null
            val raw = status.firstOrNull { it.code == code }?.value
            return when (raw) {
                is Number -> raw.toInt()
                is String -> raw.toIntOrNull()
                else -> null
            }
        }

    val brightnessRange: IntRange
        get() = when {
            brightnessCode == "bright_value_v2" -> 10..1000
            (brightnessRaw ?: 0) > 255 -> 10..1000
            brightnessCode == "bright_value" -> 25..255
            else -> 10..1000
        }

    val brightnessPercent: Int
        get() {
            val raw = brightnessRaw ?: return 100
            val range = brightnessRange
            val span = (range.last - range.first).coerceAtLeast(1)
            val ratio = ((raw - range.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            return (1 + ratio * 99f).roundToInt().coerceIn(1, 100)
        }

    fun percentToRawBrightness(percent: Int): Int {
        val clamped = percent.coerceIn(1, 100)
        val range = brightnessRange
        val span = (range.last - range.first).coerceAtLeast(1)
        val ratio = (clamped - 1).toFloat() / 99f
        return (range.first + ratio * span).roundToInt().coerceIn(range.first, range.last)
    }

    val isControllableLight: Boolean
        get() = category in LIGHT_CATEGORIES ||
            switchCode != null ||
            brightnessCode != null

    fun withUpdatedStatus(code: String, value: Any): TuyaDevice {
        val updated = status.toMutableList()
        val idx = updated.indexOfFirst { it.code == code }
        if (idx >= 0) {
            updated[idx] = TuyaStatusItem(code, value)
        } else {
            updated.add(TuyaStatusItem(code, value))
        }
        return copy(status = updated)
    }

    companion object {
        val LIGHT_CATEGORIES = setOf(
            "dj",    // Light source / smart bulb
            "dd",    // Light strip
            "fwd",   // Ambient light
            "xdd",   // Ceiling light
            "dc",    // String light
            "fsd",   // Ceiling fan light
            "gyd",   // Motion sensor light
            "tyndj", // Solar light
            "tgq",   // Dimmer
            "tgkg",  // Dimmer switch
            "syd",   // Spotlight
            "jsq"    // Light controller
        )
    }
}

data class TuyaHome(
    val homeId: String,
    val name: String
)

enum class TuyaSceneApiVersion {
    V2,
    V1
}

data class TuyaScene(
    val id: String,
    val name: String,
    val homeId: String,
    val homeName: String,
    val enabled: Boolean,
    val apiVersion: TuyaSceneApiVersion
)

data class TuyaConnectionTestResult(
    val deviceCount: Int,
    val lightCount: Int,
    val sceneCount: Int,
    val sceneWarning: String? = null
)

class TuyaCloudClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient
) {
    private data class CachedToken(
        val accessId: String,
        val accessSecret: String,
        val accessToken: String,
        val expireAtMillis: Long
    )

    private val tokenMutex = Mutex()
    private var cachedToken: CachedToken? = null

    fun invalidateToken() {
        cachedToken = null
    }

    suspend fun getAccessToken(
        credentials: TuyaCredentials,
        forceRefresh: Boolean = false
    ): String {
        requireCredentials(credentials, requireUid = false)
        return tokenMutex.withLock {
            val now = System.currentTimeMillis()
            val existing = cachedToken
            if (
                !forceRefresh &&
                existing != null &&
                existing.accessId == credentials.accessId &&
                existing.accessSecret == credentials.accessSecret &&
                now < existing.expireAtMillis
            ) {
                return@withLock existing.accessToken
            }

            val root = executeSignedRequest(
                method = "GET",
                path = "/v1.0/token",
                queryParams = mapOf("grant_type" to "1"),
                body = "",
                credentials = credentials,
                accessToken = null
            )
            val result = root.optJSONObject("result")
                ?: throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Missing result in token response",
                    endpoint = "/v1.0/token",
                    message = "Tuya token response missing result object."
                )

            val token = result.optString("access_token")
            if (token.isBlank()) {
                throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Empty access_token",
                    endpoint = "/v1.0/token",
                    message = "Tuya returned an empty access_token."
                )
            }
            val expireSeconds = result.optLong("expire_time", 7200L)
            val ttlMillis = ((expireSeconds - TOKEN_EXPIRY_BUFFER_SECONDS).coerceAtLeast(30L)) * 1000L
            cachedToken = CachedToken(
                accessId = credentials.accessId,
                accessSecret = credentials.accessSecret,
                accessToken = token,
                expireAtMillis = System.currentTimeMillis() + ttlMillis
            )
            token
        }
    }

    suspend fun getUserDevices(
        credentials: TuyaCredentials,
        refreshStatuses: Boolean = true
    ): List<TuyaDevice> {
        requireCredentials(credentials, requireUid = true)
        val path = "/v1.0/users/${credentials.userUid}/devices"
        val root = executeAuthorizedRequest(
            method = "GET",
            path = path,
            credentials = credentials
        )
        val devicesArray = extractArray(root.opt("result"), "list", "devices")
        val rawDevices = buildList {
            for (index in 0 until devicesArray.length()) {
                val obj = devicesArray.optJSONObject(index) ?: continue
                val id = obj.optString("id").trim()
                if (id.isEmpty()) continue
                add(
                    TuyaDevice(
                        id = id,
                        name = obj.optString("name").ifBlank { "Device $id" },
                        category = obj.optString("category"),
                        productName = obj.optString("product_name"),
                        online = obj.optBoolean("online", false),
                        status = parseStatusArray(obj.optJSONArray("status"))
                    )
                )
            }
        }

        if (!refreshStatuses || rawDevices.isEmpty()) {
            return rawDevices
        }

        return coroutineScope {
            rawDevices.map { device ->
                async {
                    if (device.category in NON_LIGHT_HUB_CATEGORIES && device.switchCode == null) {
                        device
                    } else {
                        try {
                            val liveStatus = getDeviceStatus(credentials, device.id)
                            if (liveStatus.isNotEmpty()) {
                                device.copy(status = liveStatus)
                            } else {
                                device
                            }
                        } catch (_: Exception) {
                            device
                        }
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun getDeviceStatus(
        credentials: TuyaCredentials,
        deviceId: String
    ): List<TuyaStatusItem> {
        requireCredentials(credentials, requireUid = false)
        val root = executeAuthorizedRequest(
            method = "GET",
            path = "/v1.0/iot-03/devices/$deviceId/status",
            credentials = credentials
        )
        val statusArray = extractArray(root.opt("result"), "status", "list")
        return parseStatusArray(statusArray)
    }

    suspend fun sendDeviceCommands(
        credentials: TuyaCredentials,
        deviceId: String,
        commands: List<TuyaCommand>
    ): Boolean {
        requireCredentials(credentials, requireUid = false)
        val cmdArray = JSONArray()
        commands.forEach { cmd ->
            cmdArray.put(
                JSONObject()
                    .put("code", cmd.code)
                    .put("value", cmd.value)
            )
        }
        val payload = JSONObject().put("commands", cmdArray).toString()
        val root = executeAuthorizedRequest(
            method = "POST",
            path = "/v1.0/iot-03/devices/$deviceId/commands",
            body = payload,
            credentials = credentials
        )
        return root.optBoolean("result", true)
    }

    suspend fun setDevicePower(
        credentials: TuyaCredentials,
        deviceId: String,
        switchCode: String,
        isOn: Boolean
    ): Boolean = sendDeviceCommands(
        credentials = credentials,
        deviceId = deviceId,
        commands = listOf(TuyaCommand(code = switchCode, value = isOn))
    )

    suspend fun setDeviceBrightness(
        credentials: TuyaCredentials,
        deviceId: String,
        brightnessCode: String,
        brightnessValue: Int,
        turnOnSwitchCode: String? = null
    ): Boolean {
        val commands = buildList {
            if (!turnOnSwitchCode.isNullOrBlank()) {
                add(TuyaCommand(code = turnOnSwitchCode, value = true))
            }
            add(TuyaCommand(code = brightnessCode, value = brightnessValue))
        }
        return sendDeviceCommands(
            credentials = credentials,
            deviceId = deviceId,
            commands = commands
        )
    }

    suspend fun getUserHomes(credentials: TuyaCredentials): List<TuyaHome> {
        requireCredentials(credentials, requireUid = true)
        val root = executeAuthorizedRequest(
            method = "GET",
            path = "/v1.0/users/${credentials.userUid}/homes",
            credentials = credentials
        )
        val array = extractArray(root.opt("result"), "list", "homes")
        return buildList {
            for (index in 0 until array.length()) {
                val obj = array.optJSONObject(index) ?: continue
                val homeId = when (val rawId = obj.opt("home_id")) {
                    is Number -> rawId.toLong().toString()
                    is String -> rawId.trim()
                    else -> ""
                }
                if (homeId.isNotEmpty()) {
                    add(
                        TuyaHome(
                            homeId = homeId,
                            name = obj.optString("name").ifBlank { "Home $homeId" }
                        )
                    )
                }
            }
        }
    }

    suspend fun getTapToRunScenes(credentials: TuyaCredentials): List<TuyaScene> {
        val homes = getUserHomes(credentials)
        if (homes.isEmpty()) return emptyList()

        val allScenes = linkedMapOf<String, TuyaScene>()
        var lastError: TuyaApiException? = null

        for (home in homes) {
            val v2Result = runCatching {
                listScenesV2(credentials, home)
            }
            val v2Scenes = v2Result.getOrNull().orEmpty()
            v2Scenes.forEach { scene -> allScenes.putIfAbsent(scene.id, scene) }

            if (v2Scenes.isEmpty()) {
                val v1Result = runCatching {
                    listScenesV1(credentials, home)
                }
                v1Result.getOrNull().orEmpty().forEach { scene ->
                    allScenes.putIfAbsent(scene.id, scene)
                }
                if (v2Result.isFailure && v1Result.isFailure) {
                    lastError = (v2Result.exceptionOrNull() as? TuyaApiException)
                        ?: (v1Result.exceptionOrNull() as? TuyaApiException)
                }
            }
        }

        if (allScenes.isEmpty() && lastError != null) {
            throw lastError
        }
        return allScenes.values.toList()
    }

    private suspend fun listScenesV2(
        credentials: TuyaCredentials,
        home: TuyaHome
    ): List<TuyaScene> {
        val root = executeAuthorizedRequest(
            method = "GET",
            path = "/v2.0/cloud/scene/rule",
            queryParams = mapOf(
                "space_id" to home.homeId,
                "type" to "scene"
            ),
            credentials = credentials
        )
        val list = extractArray(root.opt("result"), "list", "rules", "scenes")
        return buildList {
            for (index in 0 until list.length()) {
                val obj = list.optJSONObject(index) ?: continue
                val type = obj.optString("type").lowercase(Locale.UK)
                if (type.isNotBlank() && type != "scene") continue
                val id = obj.optString("id").ifBlank { obj.optString("rule_id") }.trim()
                if (id.isEmpty()) continue
                val statusStr = obj.optString("status")
                val enabled = when {
                    obj.has("enabled") -> obj.optBoolean("enabled", true)
                    statusStr.isNotBlank() -> statusStr == "enable" || statusStr == "1" || statusStr == "true"
                    else -> true
                }
                add(
                    TuyaScene(
                        id = id,
                        name = obj.optString("name").ifBlank { "Scene $id" },
                        homeId = home.homeId,
                        homeName = home.name,
                        enabled = enabled,
                        apiVersion = TuyaSceneApiVersion.V2
                    )
                )
            }
        }
    }

    private suspend fun listScenesV1(
        credentials: TuyaCredentials,
        home: TuyaHome
    ): List<TuyaScene> {
        val root = executeAuthorizedRequest(
            method = "GET",
            path = "/v1.0/homes/${home.homeId}/scenes",
            credentials = credentials
        )
        val list = extractArray(root.opt("result"), "list", "scenes")
        return buildList {
            for (index in 0 until list.length()) {
                val obj = list.optJSONObject(index) ?: continue
                val id = obj.optString("scene_id").ifBlank { obj.optString("id") }.trim()
                if (id.isEmpty()) continue
                val statusStr = obj.optString("status")
                val enabled = when {
                    obj.has("enabled") -> obj.optBoolean("enabled", true)
                    statusStr.isNotBlank() -> statusStr == "1" || statusStr.equals("enable", ignoreCase = true)
                    else -> true
                }
                add(
                    TuyaScene(
                        id = id,
                        name = obj.optString("name").ifBlank { "Scene $id" },
                        homeId = home.homeId,
                        homeName = home.name,
                        enabled = enabled,
                        apiVersion = TuyaSceneApiVersion.V1
                    )
                )
            }
        }
    }

    suspend fun triggerScene(
        credentials: TuyaCredentials,
        scene: TuyaScene
    ): Boolean {
        requireCredentials(credentials, requireUid = false)
        return when (scene.apiVersion) {
            TuyaSceneApiVersion.V2 -> {
                try {
                    triggerSceneV2(credentials, scene.id)
                } catch (v2Error: TuyaApiException) {
                    if (scene.homeId.isNotBlank()) {
                        try {
                            triggerSceneV1(credentials, scene.homeId, scene.id)
                        } catch (_: Exception) {
                            throw v2Error
                        }
                    } else {
                        throw v2Error
                    }
                }
            }

            TuyaSceneApiVersion.V1 -> {
                try {
                    triggerSceneV1(credentials, scene.homeId, scene.id)
                } catch (v1Error: TuyaApiException) {
                    try {
                        triggerSceneV2(credentials, scene.id)
                    } catch (_: Exception) {
                        throw v1Error
                    }
                }
            }
        }
    }

    private suspend fun triggerSceneV2(
        credentials: TuyaCredentials,
        ruleId: String
    ): Boolean {
        val root = executeAuthorizedRequest(
            method = "POST",
            path = "/v2.0/cloud/scene/rule/$ruleId/actions/trigger",
            body = "",
            credentials = credentials
        )
        return root.optBoolean("result", true)
    }

    private suspend fun triggerSceneV1(
        credentials: TuyaCredentials,
        homeId: String,
        sceneId: String
    ): Boolean {
        val root = executeAuthorizedRequest(
            method = "POST",
            path = "/v1.0/homes/$homeId/scenes/$sceneId/trigger",
            body = "",
            credentials = credentials
        )
        return root.optBoolean("result", true)
    }

    suspend fun testConnection(credentials: TuyaCredentials): TuyaConnectionTestResult {
        invalidateToken()
        getAccessToken(credentials, forceRefresh = true)
        val devices = getUserDevices(credentials, refreshStatuses = false)
        val lights = devices.filter { it.isControllableLight }
        var sceneWarning: String? = null
        val scenes = try {
            getTapToRunScenes(credentials)
        } catch (e: Exception) {
            sceneWarning = e.message
            emptyList()
        }
        return TuyaConnectionTestResult(
            deviceCount = devices.size,
            lightCount = lights.size,
            sceneCount = scenes.size,
            sceneWarning = sceneWarning
        )
    }

    private suspend fun executeAuthorizedRequest(
        method: String,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        body: String = "",
        credentials: TuyaCredentials
    ): JSONObject {
        val token = getAccessToken(credentials, forceRefresh = false)
        return try {
            executeSignedRequest(
                method = method,
                path = path,
                queryParams = queryParams,
                body = body,
                credentials = credentials,
                accessToken = token
            )
        } catch (e: TuyaApiException) {
            if (e.code == TUYA_ERR_TOKEN_INVALID || e.code == TUYA_ERR_TOKEN_EXPIRED) {
                val freshToken = getAccessToken(credentials, forceRefresh = true)
                executeSignedRequest(
                    method = method,
                    path = path,
                    queryParams = queryParams,
                    body = body,
                    credentials = credentials,
                    accessToken = freshToken
                )
            } else {
                throw e
            }
        }
    }

    private suspend fun executeSignedRequest(
        method: String,
        path: String,
        queryParams: Map<String, String>,
        body: String,
        credentials: TuyaCredentials,
        accessToken: String?
    ): JSONObject = withContext(Dispatchers.IO) {
        val upperMethod = method.uppercase(Locale.US)
        val canonicalPath = buildCanonicalUrl(path, queryParams)
        val timestamp = System.currentTimeMillis().toString()
        val contentSha256 = sha256HexLower(body)
        val stringToSign = "$upperMethod\n$contentSha256\n\n$canonicalPath"
        val signPayload = buildString {
            append(credentials.accessId)
            if (!accessToken.isNullOrEmpty()) {
                append(accessToken)
            }
            append(timestamp)
            append(stringToSign)
        }
        val sign = hmacSha256HexUpper(signPayload, credentials.accessSecret)

        val requestBuilder = Request.Builder()
            .url(baseUrl.trimEnd('/') + canonicalPath)
            .header("client_id", credentials.accessId)
            .header("sign", sign)
            .header("t", timestamp)
            .header("sign_method", "HMAC-SHA256")

        if (!accessToken.isNullOrEmpty()) {
            requestBuilder.header("access_token", accessToken)
        }

        when (upperMethod) {
            "GET" -> requestBuilder.get()
            "POST" -> requestBuilder.post(body.toRequestBody(JSON_MEDIA_TYPE))
            "PUT" -> requestBuilder.put(body.toRequestBody(JSON_MEDIA_TYPE))
            "DELETE" -> if (body.isEmpty()) {
                requestBuilder.delete()
            } else {
                requestBuilder.delete(body.toRequestBody(JSON_MEDIA_TYPE))
            }
            else -> requestBuilder.method(upperMethod, body.toRequestBody(JSON_MEDIA_TYPE))
        }

        val response = try {
            httpClient.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw TuyaApiException(
                code = null,
                tuyaMessage = e.message,
                endpoint = path,
                message = "Network error calling $path: ${e.message ?: "connection failed"}",
                cause = e
            )
        }

        response.use { res ->
            val rawBody = res.body?.string().orEmpty()
            val json = try {
                if (rawBody.isNotBlank()) JSONObject(rawBody) else null
            } catch (_: Exception) {
                null
            }

            if (!res.isSuccessful) {
                val tuyaCode = json?.takeIf { it.has("code") }?.optInt("code")
                val tuyaMsg = json?.optString("msg")?.takeIf { it.isNotBlank() }
                val detail = if (tuyaCode != null || tuyaMsg != null) {
                    "HTTP ${res.code} • Tuya error ${tuyaCode ?: "?"}: ${tuyaMsg ?: res.message}"
                } else {
                    "HTTP ${res.code} ${res.message}: ${rawBody.take(160)}"
                }
                throw TuyaApiException(
                    code = tuyaCode,
                    tuyaMessage = tuyaMsg,
                    endpoint = path,
                    message = "$detail ($path)"
                )
            }

            if (json == null) {
                throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Invalid JSON response",
                    endpoint = path,
                    message = "Unexpected non-JSON response from $path: ${rawBody.take(160)}"
                )
            }

            if (!json.optBoolean("success", false)) {
                val code = if (json.has("code")) json.optInt("code") else null
                val msg = json.optString("msg").ifBlank { "Unknown Tuya error" }
                throw TuyaApiException(
                    code = code,
                    tuyaMessage = msg,
                    endpoint = path,
                    message = "Tuya error ${code ?: "?"}: $msg ($path)"
                )
            }

            json
        }
    }

    private fun requireCredentials(credentials: TuyaCredentials, requireUid: Boolean) {
        if (credentials.accessId.isBlank() || credentials.accessSecret.isBlank()) {
            throw TuyaApiException(
                code = null,
                tuyaMessage = "Missing Tuya Access ID or Access Secret",
                endpoint = "config",
                message = "Configure Tuya Access ID and Access Secret in ⚙ Settings first."
            )
        }
        if (requireUid && credentials.userUid.isBlank()) {
            throw TuyaApiException(
                code = null,
                tuyaMessage = "Missing Tuya User UID",
                endpoint = "config",
                message = "Configure Tuya User UID in ⚙ Settings first."
            )
        }
    }

    private fun parseStatusArray(array: JSONArray?): List<TuyaStatusItem> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val code = item.optString("code").trim()
                if (code.isNotEmpty()) {
                    add(TuyaStatusItem(code = code, value = item.opt("value")))
                }
            }
        }
    }

    private fun extractArray(result: Any?, vararg candidateKeys: String): JSONArray = when (result) {
        is JSONArray -> result
        is JSONObject -> {
            var found: JSONArray? = null
            for (key in candidateKeys) {
                val arr = result.optJSONArray(key)
                if (arr != null) {
                    found = arr
                    break
                }
            }
            found ?: JSONArray()
        }
        else -> JSONArray()
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://openapi.tuyaeu.com"

        private const val TOKEN_EXPIRY_BUFFER_SECONDS = 60L
        private const val TUYA_ERR_TOKEN_INVALID = 1010
        private const val TUYA_ERR_TOKEN_EXPIRED = 1011

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private val NON_LIGHT_HUB_CATEGORIES = setOf(
            "wnykq", // Universal IR remote hub
            "wg2",   // Gateway / hub
            "hwkt"   // IR air conditioner
        )

        private val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        internal fun buildCanonicalUrl(path: String, queryParams: Map<String, String>): String {
            val cleanPath = if (path.startsWith("/")) path else "/$path"
            if (queryParams.isEmpty()) return cleanPath
            val sortedQuery = queryParams.entries
                .sortedBy { it.key }
                .joinToString("&") { (k, v) -> "$k=$v" }
            return "$cleanPath?$sortedQuery"
        }

        internal fun sha256HexLower(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        internal fun hmacSha256HexUpper(payload: String, secret: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            val bytes = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02X".format(it) }
        }
    }
}
