package com.example.aibutlerbrian.lepro

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.InvalidKeySpecException
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.math.roundToInt
import kotlin.random.Random

class LeproApiException(
    val code: Int? = null,
    val httpStatus: Int? = null,
    val endpoint: String,
    val detail: String,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

data class LeproDevice(
    val id: String,
    val name: String,
    val familyId: String = "",
    val series: String = "",
    val online: Boolean = true,
    val isOn: Boolean = false,
    val brightnessRaw: Int = 1000,
    val isColourMode: Boolean = false,
    val hue: Int = 0,
    val saturation: Int = 1000,
    val colourTempRaw: Int = 500
) {
    val brightnessPercent: Int
        get() {
            val clamped = brightnessRaw.coerceIn(MIN_BRIGHTNESS_RAW, MAX_BRIGHTNESS_RAW)
            val span = (MAX_BRIGHTNESS_RAW - MIN_BRIGHTNESS_RAW).toFloat()
            val ratio = ((clamped - MIN_BRIGHTNESS_RAW).toFloat() / span).coerceIn(0f, 1f)
            return (1 + ratio * 99f).roundToInt().coerceIn(1, 100)
        }

    val colourTempPercent: Int
        get() = (colourTempRaw.coerceIn(0, MAX_BRIGHTNESS_RAW) / 10f).roundToInt().coerceIn(0, 100)

    companion object {
        const val MIN_BRIGHTNESS_RAW = 10
        const val MAX_BRIGHTNESS_RAW = 1000

        fun percentToRawBrightness(percent: Int): Int {
            val clamped = percent.coerceIn(1, 100)
            val span = (MAX_BRIGHTNESS_RAW - MIN_BRIGHTNESS_RAW).toFloat()
            val ratio = (clamped - 1).toFloat() / 99f
            return (MIN_BRIGHTNESS_RAW + ratio * span).roundToInt()
                .coerceIn(MIN_BRIGHTNESS_RAW, MAX_BRIGHTNESS_RAW)
        }

        fun percentToRawColourTemp(percent: Int): Int =
            (percent.coerceIn(0, 100) * 10).coerceIn(0, MAX_BRIGHTNESS_RAW)
    }
}

data class LeproConnectionTestResult(
    val deviceCount: Int,
    val mqttHost: String,
    val mqttPort: Int,
    val devices: List<LeproDevice>
)

class LeproCloudClient(
    private val httpClient: OkHttpClient = defaultHttpClient
) {
    private val sessionMutex = Mutex()
    private val mqttMutex = Mutex()

    suspend fun getDevices(
        context: Context,
        credentials: LeproCredentials,
        queryLiveStates: Boolean = true
    ): List<LeproDevice> {
        requireCredentials(credentials)
        val session = ensureSession(context, credentials, forceRefresh = false)
        val devices = discoverDevicesWithAuthRetry(context, credentials, session)
        if (!queryLiveStates || devices.isEmpty()) {
            return devices
        }
        return try {
            val latestSession = LeproPrefs.loadCachedSession(context) ?: session
            val mqttProfile = ensureMqttProfile(context, credentials, latestSession, forceRefresh = false)
            queryDevicesStateOverMqtt(mqttProfile, latestSession, devices)
        } catch (_: Exception) {
            devices
        }
    }

    suspend fun testConnection(
        context: Context,
        credentials: LeproCredentials
    ): LeproConnectionTestResult {
        requireCredentials(credentials)
        val session = ensureSession(context, credentials, forceRefresh = false)
        val devices = discoverDevicesWithAuthRetry(context, credentials, session)
        val latestSession = LeproPrefs.loadCachedSession(context) ?: session
        val mqttProfile = ensureMqttProfile(context, credentials, latestSession, forceRefresh = true)
        val verifiedDevices = withContext(Dispatchers.IO) {
            val stateResult = try {
                queryDevicesStateOverMqtt(mqttProfile, latestSession, devices)
            } catch (e: LeproApiException) {
                throw e
            } catch (e: Exception) {
                throw LeproApiException(
                    endpoint = "mqtts://${mqttProfile.host}:${mqttProfile.port}",
                    detail = e.message ?: e.javaClass.simpleName,
                    message = "Lepro MQTT connection failed (${mqttProfile.host}:${mqttProfile.port}): ${e.message ?: e.javaClass.simpleName}",
                    cause = e
                )
            }
            if (devices.isEmpty()) {
                verifyMqttHandshake(mqttProfile, latestSession)
            }
            stateResult
        }
        return LeproConnectionTestResult(
            deviceCount = verifiedDevices.size,
            mqttHost = mqttProfile.host,
            mqttPort = mqttProfile.port,
            devices = verifiedDevices
        )
    }

    suspend fun setDevicePower(
        context: Context,
        credentials: LeproCredentials,
        deviceId: String,
        isOn: Boolean
    ) {
        val data = JSONObject().put("d1", if (isOn) 1 else 0)
        publishBatch(context, credentials, listOf(deviceId to data))
    }

    suspend fun setDevicesPower(
        context: Context,
        credentials: LeproCredentials,
        deviceIds: List<String>,
        isOn: Boolean
    ) {
        if (deviceIds.isEmpty()) return
        val batch = deviceIds.map { id ->
            id to JSONObject().put("d1", if (isOn) 1 else 0)
        }
        publishBatch(context, credentials, batch)
    }

    suspend fun setDeviceBrightness(
        context: Context,
        credentials: LeproCredentials,
        deviceId: String,
        brightnessPercent: Int,
        turnOn: Boolean = false
    ) {
        setDevicesBrightness(
            context = context,
            credentials = credentials,
            deviceIds = listOf(deviceId),
            brightnessPercent = brightnessPercent,
            turnOn = turnOn
        )
    }

    suspend fun setDevicesBrightness(
        context: Context,
        credentials: LeproCredentials,
        deviceIds: List<String>,
        brightnessPercent: Int,
        turnOn: Boolean = false
    ) {
        if (deviceIds.isEmpty()) return
        val raw = LeproDevice.percentToRawBrightness(brightnessPercent)
        val batch = deviceIds.map { id ->
            val data = JSONObject()
                .put("d2", 0)
                .put("d3", raw)
            if (turnOn) {
                data.put("d1", 1)
            }
            id to data
        }
        publishBatch(context, credentials, batch)
    }

    suspend fun setDeviceColor(
        context: Context,
        credentials: LeproCredentials,
        deviceId: String,
        hue: Int,
        saturation: Int = 1000,
        brightnessPercent: Int = 100,
        turnOn: Boolean = true
    ) {
        setDevicesColor(
            context = context,
            credentials = credentials,
            deviceIds = listOf(deviceId),
            hue = hue,
            saturation = saturation,
            brightnessPercent = brightnessPercent,
            turnOn = turnOn
        )
    }

    suspend fun setDevicesColor(
        context: Context,
        credentials: LeproCredentials,
        deviceIds: List<String>,
        hue: Int,
        saturation: Int = 1000,
        brightnessPercent: Int = 100,
        turnOn: Boolean = true
    ) {
        if (deviceIds.isEmpty()) return
        val rawBrightness = LeproDevice.percentToRawBrightness(brightnessPercent)
        val clampedHue = hue.coerceIn(0, 360)
        val clampedSat = saturation.coerceIn(0, 1000)
        val batch = deviceIds.map { id ->
            val data = JSONObject()
                .put("d2", 1)
                .put("d3", rawBrightness)
                .put("d4", clampedHue)
                .put("d5", clampedSat)
            if (turnOn) {
                data.put("d1", 1)
            }
            id to data
        }
        publishBatch(context, credentials, batch)
    }

    suspend fun setDeviceColourTemp(
        context: Context,
        credentials: LeproCredentials,
        deviceId: String,
        tempPercent: Int,
        brightnessPercent: Int? = null,
        turnOn: Boolean = true
    ) {
        setDevicesColourTemp(
            context = context,
            credentials = credentials,
            deviceIds = listOf(deviceId),
            tempPercent = tempPercent,
            brightnessPercent = brightnessPercent,
            turnOn = turnOn
        )
    }

    suspend fun setDevicesColourTemp(
        context: Context,
        credentials: LeproCredentials,
        deviceIds: List<String>,
        tempPercent: Int,
        brightnessPercent: Int? = null,
        turnOn: Boolean = true
    ) {
        if (deviceIds.isEmpty()) return
        val rawTemp = LeproDevice.percentToRawColourTemp(tempPercent)
        val rawBright = brightnessPercent?.let { LeproDevice.percentToRawBrightness(it) }
        val batch = deviceIds.map { id ->
            val data = JSONObject()
                .put("d2", 0)
                .put("d6", rawTemp)
            if (rawBright != null) {
                data.put("d3", rawBright)
            }
            if (turnOn) {
                data.put("d1", 1)
            }
            id to data
        }
        publishBatch(context, credentials, batch)
    }

    private suspend fun publishBatch(
        context: Context,
        credentials: LeproCredentials,
        commands: List<Pair<String, JSONObject>>
    ) {
        requireCredentials(credentials)
        val session = ensureSession(context, credentials, forceRefresh = false)
        var mqttProfile = ensureMqttProfile(context, credentials, session, forceRefresh = false)

        mqttMutex.withLock {
            try {
                publishOverMqtt(mqttProfile, session, commands)
            } catch (firstErr: Exception) {
                // Retry once with freshly fetched MQTT certificates from /user/profile
                // (without re-calling /user/login unless token expired).
                val refreshedSession = ensureSession(context, credentials, forceRefresh = false)
                mqttProfile = try {
                    ensureMqttProfile(context, credentials, refreshedSession, forceRefresh = true)
                } catch (_: Exception) {
                    throw if (firstErr is LeproApiException) firstErr else LeproApiException(
                        endpoint = "mqtts://${mqttProfile.host}:${mqttProfile.port}",
                        detail = firstErr.message ?: firstErr.javaClass.simpleName,
                        message = "Lepro MQTT publish failed (${mqttProfile.host}:${mqttProfile.port}): ${firstErr.message ?: firstErr.javaClass.simpleName}",
                        cause = firstErr
                    )
                }
                publishOverMqtt(mqttProfile, refreshedSession, commands)
            }
        }
    }

    private suspend fun ensureSession(
        context: Context,
        credentials: LeproCredentials,
        forceRefresh: Boolean
    ): LeproCachedSession = sessionMutex.withLock {
        if (!forceRefresh) {
            val cached = LeproPrefs.loadCachedSession(context)
            if (cached != null && cached.isValidFor(credentials.email)) {
                return@withLock cached
            }
        }
        loginAndCache(context, credentials)
    }

    private suspend fun loginAndCache(
        context: Context,
        credentials: LeproCredentials
    ): LeproCachedSession {
        val nowSeconds = System.currentTimeMillis() / 1000L
        val body = JSONObject()
            .put("platform", "2")
            .put("account", credentials.email)
            .put("password", credentials.password)
            .put("mac", persistentMac(credentials.email))
            .put("timestamp", nowSeconds.toString())
            .put("language", DEFAULT_LANGUAGE)
            .put("fcmToken", "")

        val (resolvedHost, data) = executeRestRequest(
            host = DEFAULT_HOST,
            method = "POST",
            path = "/user/login",
            jsonBody = body,
            token = null
        )

        val dataObj = data as? JSONObject
            ?: throw LeproApiException(
                endpoint = "/user/login",
                detail = "Missing login data object",
                message = "Lepro login response missing data object (/user/login)."
            )

        val token = dataObj.optString("token").trim()
        if (token.isEmpty()) {
            throw LeproApiException(
                endpoint = "/user/login",
                detail = "Empty token in login response",
                message = "Lepro login succeeded without returning a session token (/user/login)."
            )
        }
        val secret = dataObj.optString("secret").trim()
        val uid = dataObj.optString("uid").trim()
        val expiresAtMillis = resolveExpiryMillis(dataObj)

        val session = LeproCachedSession(
            email = credentials.email,
            token = token,
            secret = secret,
            uid = uid,
            apiHost = resolvedHost,
            expiresAtMillis = expiresAtMillis
        )
        LeproPrefs.saveCachedSession(context, session)
        return session
    }

    private suspend fun ensureMqttProfile(
        context: Context,
        credentials: LeproCredentials,
        session: LeproCachedSession,
        forceRefresh: Boolean
    ): LeproMqttProfile {
        if (!forceRefresh) {
            val cached = LeproPrefs.loadCachedMqttProfile(context, credentials.email)
            if (cached != null && cached.isComplete) {
                return cached
            }
        }
        val profile = fetchProfileWithAuthRetry(context, credentials, session)
        LeproPrefs.saveCachedMqttProfile(context, credentials.email, profile)
        return profile
    }

    private suspend fun fetchProfileWithAuthRetry(
        context: Context,
        credentials: LeproCredentials,
        initialSession: LeproCachedSession
    ): LeproMqttProfile {
        return executeWithAuthRetry(context, credentials, initialSession) { activeSession ->
            val (resolvedHost, data) = executeRestRequest(
                host = activeSession.apiHost,
                method = "GET",
                path = "/user/profile",
                jsonBody = null,
                token = activeSession.token
            )
            val dataObj = data as? JSONObject
                ?: throw LeproApiException(
                    endpoint = "/user/profile",
                    detail = "Missing profile data object",
                    message = "Lepro /user/profile returned invalid data."
                )
            val mqttObj = dataObj.optJSONObject("mqtt")
                ?: throw LeproApiException(
                    endpoint = "/user/profile",
                    detail = "Missing mqtt section in profile",
                    message = "Lepro /user/profile did not include MQTT broker settings."
                )
            val mqttHost = mqttObj.optString("host").trim()
            val mqttPort = when (val rawPort = mqttObj.opt("port")) {
                is Number -> rawPort.toInt()
                is String -> rawPort.trim().toIntOrNull() ?: DEFAULT_MQTT_PORT
                else -> DEFAULT_MQTT_PORT
            }
            val rootRaw = mqttObj.optString("root").trim()
            val certRaw = mqttObj.optString("cert").trim()
            val keyRaw = mqttObj.optString("key")
                .ifBlank { mqttObj.optString("privateKey") }
                .ifBlank { mqttObj.optString("private_key") }
                .trim()

            if (mqttHost.isEmpty() || rootRaw.isEmpty() || certRaw.isEmpty()) {
                throw LeproApiException(
                    endpoint = "/user/profile",
                    detail = "Incomplete MQTT credentials (host/root/cert)",
                    message = "Lepro /user/profile returned incomplete MQTT broker or certificate fields."
                )
            }

            val rootCaPem = resolvePemOrDownload(rootRaw, resolvedHost, activeSession.token)
            val clientCertPem = resolvePemOrDownload(certRaw, resolvedHost, activeSession.token)
            val clientKeyPem = if (keyRaw.isNotEmpty()) {
                resolvePemOrDownload(keyRaw, resolvedHost, activeSession.token)
            } else {
                ""
            }

            LeproMqttProfile(
                host = mqttHost,
                port = mqttPort,
                rootCaPem = rootCaPem,
                clientCertPem = clientCertPem,
                clientKeyPem = clientKeyPem
            )
        }
    }

    private suspend fun discoverDevicesWithAuthRetry(
        context: Context,
        credentials: LeproCredentials,
        initialSession: LeproCachedSession
    ): List<LeproDevice> {
        return executeWithAuthRetry(context, credentials, initialSession) { activeSession ->
            val ts = System.currentTimeMillis() / 1000L
            val families = fetchFamilyIds(activeSession, ts)
            val discovered = linkedMapOf<String, LeproDevice>()

            if (families.isNotEmpty()) {
                var lastFamilyError: Exception? = null
                var anyFamilySucceeded = false
                for (fid in families) {
                    try {
                        val list = fetchDevicesForFamily(activeSession, fid, ts)
                        anyFamilySucceeded = true
                        for (device in list) {
                            discovered[device.id] = mergeDevice(discovered[device.id], device)
                        }
                    } catch (e: LeproApiException) {
                        if (isAuthError(e)) throw e
                        lastFamilyError = e
                    }
                }
                if (!anyFamilySucceeded && lastFamilyError != null) {
                    throw lastFamilyError
                }
            } else {
                val directList = fetchDirectDeviceList(activeSession, ts)
                for (device in directList) {
                    discovered[device.id] = mergeDevice(discovered[device.id], device)
                }
            }

            discovered.values.toList()
        }
    }

    private suspend fun fetchFamilyIds(session: LeproCachedSession, ts: Long): List<String> {
        val data = try {
            executeRestRequest(
                host = session.apiHost,
                method = "GET",
                path = "/family/list/timestamp/$ts",
                jsonBody = null,
                token = session.token
            ).second
        } catch (firstErr: LeproApiException) {
            if (isAuthError(firstErr)) throw firstErr
            try {
                executeRestRequest(
                    host = session.apiHost,
                    method = "GET",
                    path = "/family/list",
                    jsonBody = null,
                    token = session.token
                ).second
            } catch (_: Exception) {
                throw firstErr
            }
        }
        val array = extractJsonArray(data, "list", "families")
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val fid = obj.optString("fid")
                    .ifBlank { obj.optString("familyId") }
                    .ifBlank { obj.optString("id") }
                    .trim()
                if (fid.isNotEmpty() && fid !in this) {
                    add(fid)
                }
            }
        }
    }

    private suspend fun fetchDevicesForFamily(
        session: LeproCachedSession,
        fid: String,
        ts: Long
    ): List<LeproDevice> {
        val candidatePaths = listOf(
            "/v3/device/list/fid/$fid/timestamp/$ts",
            "/device/list/fid/$fid/timestamp/$ts",
            "/device/list?fid=$fid&timestamp=$ts"
        )
        var lastError: LeproApiException? = null
        for (path in candidatePaths) {
            try {
                val (_, data) = executeRestRequest(
                    host = session.apiHost,
                    method = "GET",
                    path = path,
                    jsonBody = null,
                    token = session.token
                )
                return parseDevices(data, defaultFamilyId = fid)
            } catch (e: LeproApiException) {
                if (isAuthError(e)) throw e
                lastError = e
                if (e.httpStatus != 404 && e.httpStatus != 405) {
                    break
                }
            }
        }
        throw lastError ?: LeproApiException(
            endpoint = "/device/list",
            detail = "Failed to load devices for family $fid",
            message = "Failed to load Lepro devices for family $fid."
        )
    }

    private suspend fun fetchDirectDeviceList(
        session: LeproCachedSession,
        ts: Long
    ): List<LeproDevice> {
        val (_, data) = executeRestRequest(
            host = session.apiHost,
            method = "GET",
            path = "/device/list?timestamp=$ts",
            jsonBody = null,
            token = session.token
        )
        return parseDevices(data, defaultFamilyId = "")
    }

    private fun parseDevices(data: Any?, defaultFamilyId: String): List<LeproDevice> {
        val array = extractJsonArray(data, "list", "devices")
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("did")
                    .ifBlank { obj.optString("deviceId") }
                    .ifBlank { obj.optString("id") }
                    .trim()
                if (id.isEmpty()) continue

                // Skip cameras or explicitly non-light/non-plug device types if reported
                val devType = parseNullableInt(obj.opt("type"))
                    ?: parseNullableInt(obj.opt("deviceType"))
                    ?: parseNullableInt(obj.opt("devType"))
                if (devType != null && devType !in SUPPORTED_DEVICE_TYPES) {
                    continue
                }

                val name = extractDeviceName(obj, fallback = "Lepro Bulb $id")
                val fid = obj.optString("fid").trim().ifBlank { defaultFamilyId }
                val series = obj.optString("series")
                    .ifBlank { obj.optString("pid") }
                    .trim()

                val online = parseOnlineFlag(obj)
                val initialPower = parseNullableInt(obj.opt("d1")) == 1
                val initialBrightness = parseNullableInt(obj.opt("d3"))
                    ?.coerceIn(LeproDevice.MIN_BRIGHTNESS_RAW, LeproDevice.MAX_BRIGHTNESS_RAW)
                    ?: LeproDevice.MAX_BRIGHTNESS_RAW

                add(
                    LeproDevice(
                        id = id,
                        name = name,
                        familyId = fid,
                        series = series,
                        online = online,
                        isOn = initialPower,
                        brightnessRaw = initialBrightness
                    )
                )
            }
        }
    }

    private fun extractDeviceName(obj: JSONObject, fallback: String): String {
        val keys = listOf("friendlyName", "nickname", "deviceName", "devName", "name", "mac")
        for (key in keys) {
            val value = obj.optString(key).trim()
            if (value.isNotEmpty()) {
                if (key == "name") {
                    val series = obj.optString("series").trim()
                    val serial = obj.optString("deviceSn").trim()
                    if (series.isNotEmpty() && serial.isNotEmpty() && value == "${series}_$serial") {
                        return series
                    }
                }
                return value
            }
        }
        return fallback
    }

    private fun parseOnlineFlag(obj: JSONObject): Boolean {
        for (key in listOf("online", "isOnline", "onlineStatus")) {
            if (obj.has(key) && !obj.isNull(key)) {
                return when (val raw = obj.opt(key)) {
                    is Boolean -> raw
                    is Number -> raw.toInt() != 0
                    is String -> raw == "1" || raw.equals("true", ignoreCase = true) || raw.equals("online", ignoreCase = true)
                    else -> true
                }
            }
        }
        return true
    }

    private fun mergeDevice(existing: LeproDevice?, incoming: LeproDevice): LeproDevice {
        if (existing == null) return incoming
        return existing.copy(
            name = incoming.name.ifBlank { existing.name },
            familyId = existing.familyId.ifBlank { incoming.familyId },
            series = incoming.series.ifBlank { existing.series },
            online = incoming.online || existing.online
        )
    }

    private suspend fun <T> executeWithAuthRetry(
        context: Context,
        credentials: LeproCredentials,
        initialSession: LeproCachedSession,
        block: suspend (LeproCachedSession) -> T
    ): T {
        return try {
            block(initialSession)
        } catch (e: LeproApiException) {
            if (isAuthError(e)) {
                LeproPrefs.clearCachedSession(context)
                val freshSession = ensureSession(context, credentials, forceRefresh = true)
                block(freshSession)
            } else {
                throw e
            }
        }
    }

    private fun isAuthError(e: LeproApiException): Boolean {
        return e.httpStatus == 401 || e.code in AUTH_ERROR_CODES
    }

    private suspend fun executeRestRequest(
        host: String,
        method: String,
        path: String,
        jsonBody: JSONObject?,
        token: String?,
        redirected: Boolean = false
    ): Pair<String, Any> = withContext(Dispatchers.IO) {
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val url = "https://$host$cleanPath"
        val ts = (System.currentTimeMillis() / 1000L).toString()

        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("App-Name", APP_NAME)
            .header("App-Version", APP_VERSION)
            .header("Platform", "2")
            .header("Language", DEFAULT_LANGUAGE)
            .header("Slanguage", DEFAULT_LANGUAGE)
            .header("Timestamp", ts)
            .header("User-Agent", "LE/$APP_VERSION (Android)")

        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
            reqBuilder.header("token", token)
        }

        when (method.uppercase(Locale.US)) {
            "GET" -> reqBuilder.get()
            "POST" -> {
                val payload = (jsonBody ?: JSONObject()).toString()
                reqBuilder.post(payload.toRequestBody(JSON_MEDIA_TYPE))
            }
            else -> reqBuilder.method(method.uppercase(Locale.US), jsonBody?.toString()?.toRequestBody(JSON_MEDIA_TYPE))
        }

        val response = try {
            httpClient.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw LeproApiException(
                endpoint = cleanPath,
                detail = e.message ?: "connection failed",
                message = "Lepro network error on $cleanPath: ${e.message ?: "connection failed"}",
                cause = e
            )
        }

        val (httpCode, httpMessage, rawBody) = response.use { res ->
            Triple(res.code, res.message, res.body?.string().orEmpty())
        }

        val json = try {
            if (rawBody.isNotBlank()) JSONObject(rawBody) else null
        } catch (_: Exception) {
            null
        }

        if (httpCode !in 200..299) {
            val apiCode = json?.let { parseNullableInt(it.opt("code")) }
            val apiMsg = json?.optString("msg")
                ?.ifBlank { json.optString("message") }
                ?.takeIf { it.isNotBlank() }
                ?: rawBody.take(180).ifBlank { httpMessage }
            throw LeproApiException(
                code = apiCode,
                httpStatus = httpCode,
                endpoint = cleanPath,
                detail = apiMsg,
                message = "Lepro HTTP $httpCode${if (apiCode != null) " (code $apiCode)" else ""}: $apiMsg ($cleanPath)"
            )
        }

        if (json == null) {
            throw LeproApiException(
                httpStatus = httpCode,
                endpoint = cleanPath,
                detail = "Non-JSON response",
                message = "Lepro returned non-JSON response on $cleanPath: ${rawBody.take(160)}"
            )
        }

        val code = parseNullableInt(json.opt("code"))
        if (code == -100 && !redirected) {
            val redirectHost = json.optJSONObject("data")?.optString("apiHost")?.trim().orEmpty()
            if (redirectHost.isNotEmpty() && redirectHost.endsWith(".lepro.com")) {
                return@withContext executeRestRequest(
                    host = redirectHost,
                    method = method,
                    path = cleanPath,
                    jsonBody = jsonBody,
                    token = token,
                    redirected = true
                )
            }
        }

        if (code != null && code != 0) {
            val apiMsg = json.optString("msg")
                .ifBlank { json.optString("message") }
                .ifBlank { "Request rejected" }
            throw LeproApiException(
                code = code,
                httpStatus = httpCode,
                endpoint = cleanPath,
                detail = apiMsg,
                message = "Lepro error $code: $apiMsg ($cleanPath)"
            )
        }

        val dataValue = json.opt("data") ?: JSONObject()
        host to dataValue
    }

    private suspend fun resolvePemOrDownload(
        value: String,
        apiHost: String,
        token: String
    ): String = withContext(Dispatchers.IO) {
        if ("-----BEGIN" in value) {
            return@withContext value
        }
        if (!value.startsWith("http://", ignoreCase = true) && !value.startsWith("https://", ignoreCase = true)) {
            throw LeproApiException(
                endpoint = "/user/profile",
                detail = "Unexpected certificate payload",
                message = "Lepro MQTT certificate from /user/profile is neither PEM nor URL."
            )
        }
        val reqBuilder = Request.Builder().url(value).get()
        if (value.startsWith("https://$apiHost/", ignoreCase = true)) {
            val ts = (System.currentTimeMillis() / 1000L).toString()
            reqBuilder
                .header("Authorization", "Bearer $token")
                .header("token", token)
                .header("App-Name", APP_NAME)
                .header("App-Version", APP_VERSION)
                .header("Platform", "2")
                .header("Timestamp", ts)
        }
        val response = try {
            httpClient.newCall(reqBuilder.build()).execute()
        } catch (e: IOException) {
            throw LeproApiException(
                endpoint = value,
                detail = e.message ?: "download failed",
                message = "Failed to download Lepro MQTT certificate: ${e.message ?: "network error"}",
                cause = e
            )
        }
        response.use { res ->
            val body = res.body?.string().orEmpty()
            if (!res.isSuccessful || "-----BEGIN" !in body) {
                throw LeproApiException(
                    httpStatus = res.code,
                    endpoint = value,
                    detail = "HTTP ${res.code} certificate download failed",
                    message = "Failed to download Lepro MQTT certificate (HTTP ${res.code})."
                )
            }
            body
        }
    }

    // ---- Pure-Java mTLS MQTT 3.1.1 Transport ----

    private suspend fun verifyMqttHandshake(
        profile: LeproMqttProfile,
        session: LeproCachedSession
    ) = withContext(Dispatchers.IO) {
        openMqttSocket(profile, session).use { conn ->
            conn.pingAndExpectResp()
            conn.disconnect()
        }
    }

    private suspend fun publishOverMqtt(
        profile: LeproMqttProfile,
        session: LeproCachedSession,
        commands: List<Pair<String, JSONObject>>
    ) = withContext(Dispatchers.IO) {
        openMqttSocket(profile, session).use { conn ->
            val epochSeconds = System.currentTimeMillis() / 1000L
            for ((deviceId, dataObj) in commands) {
                val envelope = JSONObject()
                    .put("id", Random.nextInt(1, 1_000_000_000))
                    .put("t", epochSeconds)
                    .put("d", dataObj)
                    .toString()
                conn.publishQos0(
                    topic = "le/$deviceId/prp/set",
                    payload = envelope.toByteArray(Charsets.UTF_8)
                )
            }
            // PINGREQ/PINGRESP confirms the broker processed our PUBLISH without dropping the session.
            conn.pingAndExpectResp()
            conn.disconnect()
        }
    }

    private suspend fun queryDevicesStateOverMqtt(
        profile: LeproMqttProfile,
        session: LeproCachedSession,
        devices: List<LeproDevice>
    ): List<LeproDevice> = withContext(Dispatchers.IO) {
        if (devices.isEmpty()) return@withContext devices
        val stateById = devices.associateBy { it.id }.toMutableMap()
        val respondedIds = mutableSetOf<String>()

        openMqttSocket(profile, session).use { conn ->
            val topics = devices.flatMap { d ->
                listOf("le/${d.id}/prp/getr", "le/${d.id}/prp/rpt")
            }
            conn.subscribe(topics)

            val queryPayload = JSONObject()
                .put("d", JSONArray(listOf("d1", "d2", "d3", "d4", "d5", "d6", "online")))
                .toString()
                .toByteArray(Charsets.UTF_8)

            for (device in devices) {
                conn.publishQos0("le/${device.id}/prp/get", queryPayload)
            }

            val deadline = System.currentTimeMillis() + STATE_QUERY_WINDOW_MILLIS
            while (System.currentTimeMillis() < deadline && respondedIds.size < devices.size) {
                val remainingMs = (deadline - System.currentTimeMillis()).coerceIn(100L, STATE_QUERY_WINDOW_MILLIS)
                val packet = conn.readNextPacket(timeoutMs = remainingMs.toInt()) ?: break
                if ((packet.firstByte and 0xF0) == MQTT_PUBLISH) {
                    val parsed = parsePublishPacket(packet.firstByte, packet.body) ?: continue
                    val parts = parsed.first.split("/")
                    if (parts.size >= 4 && parts[0] == "le" && parts[2] == "prp") {
                        val did = parts[1]
                        val existing = stateById[did] ?: continue
                        val updated = applyMqttStateReport(existing, parsed.second)
                        if (updated != null) {
                            stateById[did] = updated
                            respondedIds.add(did)
                        }
                    }
                }
            }
            conn.disconnect()
        }
        devices.map { stateById[it.id] ?: it }
    }

    private fun applyMqttStateReport(device: LeproDevice, payloadText: String): LeproDevice? {
        val json = try {
            JSONObject(payloadText)
        } catch (_: Exception) {
            return null
        }
        val d = json.optJSONObject("d") ?: return null
        var isOn = device.isOn
        var brightnessRaw = device.brightnessRaw
        var online = device.online
        var isColourMode = device.isColourMode
        var hue = device.hue
        var saturation = device.saturation
        var colourTempRaw = device.colourTempRaw

        if (d.has("d1") && !d.isNull("d1")) {
            parseNullableInt(d.opt("d1"))?.let { isOn = it != 0 }
        }
        if (d.has("d2") && !d.isNull("d2")) {
            parseNullableInt(d.opt("d2"))?.let { isColourMode = it == 1 }
        }
        if (d.has("d3") && !d.isNull("d3")) {
            parseNullableInt(d.opt("d3"))?.let {
                brightnessRaw = it.coerceIn(LeproDevice.MIN_BRIGHTNESS_RAW, LeproDevice.MAX_BRIGHTNESS_RAW)
            }
        }
        if (d.has("d4") && !d.isNull("d4")) {
            parseNullableInt(d.opt("d4"))?.let { hue = it.coerceIn(0, 360) }
        }
        if (d.has("d5") && !d.isNull("d5")) {
            parseNullableInt(d.opt("d5"))?.let { saturation = it.coerceIn(0, 1000) }
        }
        if (d.has("d6") && !d.isNull("d6")) {
            parseNullableInt(d.opt("d6"))?.let { colourTempRaw = it.coerceIn(0, LeproDevice.MAX_BRIGHTNESS_RAW) }
        }
        if (d.has("online") && !d.isNull("online")) {
            parseNullableInt(d.opt("online"))?.let { online = it != 0 }
        }
        return device.copy(
            online = online,
            isOn = isOn,
            brightnessRaw = brightnessRaw,
            isColourMode = isColourMode,
            hue = hue,
            saturation = saturation,
            colourTempRaw = colourTempRaw
        )
    }

    private fun openMqttSocket(
        profile: LeproMqttProfile,
        session: LeproCachedSession
    ): MqttTlsConnection {
        val endpoint = "mqtts://${profile.host}:${profile.port}"
        val sslContext = try {
            buildMtlsSslContext(profile)
        } catch (e: Exception) {
            throw LeproApiException(
                endpoint = endpoint,
                detail = e.message ?: e.javaClass.simpleName,
                message = "Lepro MQTT mTLS certificate setup failed: ${e.message ?: e.javaClass.simpleName}",
                cause = e
            )
        }

        val socket = try {
            (sslContext.socketFactory.createSocket() as SSLSocket).also { s ->
                s.connect(InetSocketAddress(profile.host, profile.port), MQTT_CONNECT_TIMEOUT_MS)
                s.soTimeout = MQTT_READ_TIMEOUT_MS
                val params = s.sslParameters
                params.serverNames = listOf(SNIHostName(profile.host))
                s.sslParameters = params
                s.startHandshake()
            }
        } catch (e: Exception) {
            throw LeproApiException(
                endpoint = endpoint,
                detail = e.message ?: e.javaClass.simpleName,
                message = "Lepro MQTT TLS handshake failed ($endpoint): ${e.message ?: e.javaClass.simpleName}",
                cause = e
            )
        }

        val conn = MqttTlsConnection(socket, endpoint)
        try {
            val clientIdSuffix = session.secret.ifBlank {
                sha256Hex(session.email.ifBlank { session.token }).take(32)
            }
            val clientId = "lepro-app-$clientIdSuffix".take(64)
            conn.connect(clientId)
            return conn
        } catch (e: Exception) {
            conn.close()
            if (e is LeproApiException) throw e
            throw LeproApiException(
                endpoint = endpoint,
                detail = e.message ?: e.javaClass.simpleName,
                message = "Lepro MQTT CONNECT failed ($endpoint): ${e.message ?: e.javaClass.simpleName}",
                cause = e
            )
        }
    }

    private fun buildMtlsSslContext(profile: LeproMqttProfile): SSLContext {
        val certFactory = CertificateFactory.getInstance("X.509")

        val caCerts = parseCertificates(certFactory, profile.rootCaPem)
        if (caCerts.isEmpty()) {
            throw IllegalArgumentException("No X.509 root CA certificates found")
        }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            caCerts.forEachIndexed { idx, cert ->
                setCertificateEntry("ca_$idx", cert)
            }
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(trustStore)
        }

        val clientCerts = parseCertificates(certFactory, profile.clientCertPem)
        if (clientCerts.isEmpty()) {
            throw IllegalArgumentException("No X.509 client certificates found")
        }
        val privateKey = parseRsaPrivateKey(profile.clientKeyPem.ifBlank { DEFAULT_LEPRO_MQTT_KEY_B64 })

        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("client", privateKey, CharArray(0), clientCerts.toTypedArray())
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, CharArray(0))
        }

        return SSLContext.getInstance("TLSv1.2").apply {
            init(kmf.keyManagers, tmf.trustManagers, null)
        }
    }

    private fun parseCertificates(
        factory: CertificateFactory,
        pemText: String
    ): List<X509Certificate> {
        val stream = ByteArrayInputStream(pemText.toByteArray(Charsets.UTF_8))
        return factory.generateCertificates(stream).mapNotNull { it as? X509Certificate }
    }

    private fun parseRsaPrivateKey(pemOrBase64: String): PrivateKey {
        val cleaned = pemOrBase64
            .replace(Regex("-----BEGIN [^-]+-----"), "")
            .replace(Regex("-----END [^-]+-----"), "")
            .replace(Regex("\\s+"), "")
        val rawDer = Base64.decode(cleaned, Base64.DEFAULT)
        val keyFactory = KeyFactory.getInstance("RSA")
        return try {
            keyFactory.generatePrivate(PKCS8EncodedKeySpec(rawDer))
        } catch (_: InvalidKeySpecException) {
            val pkcs8Der = wrapPkcs1InPkcs8(rawDer)
            keyFactory.generatePrivate(PKCS8EncodedKeySpec(pkcs8Der))
        }
    }

    private fun wrapPkcs1InPkcs8(pkcs1Der: ByteArray): ByteArray {
        val version = byteArrayOf(0x02, 0x01, 0x00)
        // AlgorithmIdentifier: SEQUENCE { OID 1.2.840.113549.1.1.1 (rsaEncryption), NULL }
        val algId = byteArrayOf(
            0x30, 0x0D,
            0x06, 0x09,
            0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01,
            0x05, 0x00
        )
        val octetString = derEncode(0x04, pkcs1Der)
        val body = ByteArrayOutputStream(version.size + algId.size + octetString.size).apply {
            write(version)
            write(algId)
            write(octetString)
        }.toByteArray()
        return derEncode(0x30, body)
    }

    private fun derEncode(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 6)
        out.write(tag)
        val len = content.size
        when {
            len < 0x80 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write((len shr 16) and 0xFF)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private data class MqttPacket(val firstByte: Int, val body: ByteArray)

    private class MqttTlsConnection(
        private val socket: SSLSocket,
        private val endpoint: String
    ) : AutoCloseable {
        private val input = BufferedInputStream(socket.inputStream)
        private val output = BufferedOutputStream(socket.outputStream)
        private var nextPacketId = 1

        fun connect(clientId: String) {
            val variableAndPayload = ByteArrayOutputStream().apply {
                writeUtf8(this, "MQTT")
                write(0x04) // Protocol Level 4 = MQTT 3.1.1
                write(0x02) // Clean Session = 1
                write(0x00) // Keep Alive MSB
                write(0x3C) // Keep Alive LSB = 60s
                writeUtf8(this, clientId)
            }.toByteArray()

            writePacket(MQTT_CONNECT, variableAndPayload)
            val ack = readPacketStrict()
            if ((ack.firstByte and 0xF0) != MQTT_CONNACK || ack.body.size < 2) {
                throw LeproApiException(
                    endpoint = endpoint,
                    detail = "Unexpected MQTT response 0x${ack.firstByte.toString(16)}",
                    message = "Lepro MQTT broker returned unexpected CONNACK packet ($endpoint)."
                )
            }
            val returnCode = ack.body[1].toInt() and 0xFF
            if (returnCode != 0) {
                val reason = when (returnCode) {
                    1 -> "Unacceptable protocol version"
                    2 -> "Identifier rejected"
                    3 -> "Server unavailable"
                    4 -> "Bad username or password"
                    5 -> "Not authorized"
                    else -> "CONNACK code $returnCode"
                }
                throw LeproApiException(
                    code = returnCode,
                    endpoint = endpoint,
                    detail = reason,
                    message = "Lepro MQTT CONNACK error $returnCode: $reason ($endpoint)"
                )
            }
        }

        fun subscribe(topics: List<String>) {
            if (topics.isEmpty()) return
            val packetId = nextPacketId++
            val body = ByteArrayOutputStream().apply {
                write((packetId shr 8) and 0xFF)
                write(packetId and 0xFF)
                for (topic in topics) {
                    writeUtf8(this, topic)
                    write(0x00) // QoS 0
                }
            }.toByteArray()
            writePacket(MQTT_SUBSCRIBE, body)
        }

        fun publishQos0(topic: String, payload: ByteArray) {
            val body = ByteArrayOutputStream(topic.length + payload.size + 4).apply {
                writeUtf8(this, topic)
                write(payload)
            }.toByteArray()
            writePacket(MQTT_PUBLISH, body)
        }

        fun pingAndExpectResp() {
            writePacket(MQTT_PINGREQ, ByteArray(0))
            val deadline = System.currentTimeMillis() + MQTT_READ_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                val remaining = (deadline - System.currentTimeMillis()).coerceIn(200L, MQTT_READ_TIMEOUT_MS.toLong())
                val packet = readNextPacket(remaining.toInt())
                    ?: throw LeproApiException(
                        endpoint = endpoint,
                        detail = "Broker closed or timed out before PINGRESP",
                        message = "Lepro MQTT broker rejected publish or closed connection before PINGRESP ($endpoint)."
                    )
                if ((packet.firstByte and 0xF0) == MQTT_PINGRESP) {
                    return
                }
            }
            throw LeproApiException(
                endpoint = endpoint,
                detail = "Timed out waiting for PINGRESP",
                message = "Lepro MQTT broker timed out confirming publish ($endpoint)."
            )
        }

        fun disconnect() {
            try {
                writePacket(MQTT_DISCONNECT, ByteArray(0))
            } catch (_: Exception) {
                // Ignore disconnect errors on closing socket
            }
        }

        fun readNextPacket(timeoutMs: Int): MqttPacket? {
            socket.soTimeout = timeoutMs
            return try {
                readPacketStrict()
            } catch (_: SocketTimeoutException) {
                null
            } catch (_: EOFException) {
                null
            }
        }

        private fun readPacketStrict(): MqttPacket {
            val firstByte = input.read()
            if (firstByte < 0) {
                throw EOFException("MQTT broker closed connection ($endpoint)")
            }
            val remainingLength = readRemainingLength(input)
            val body = ByteArray(remainingLength)
            var offset = 0
            while (offset < remainingLength) {
                val read = input.read(body, offset, remainingLength - offset)
                if (read < 0) {
                    throw EOFException("Unexpected EOF reading MQTT packet payload ($endpoint)")
                }
                offset += read
            }
            return MqttPacket(firstByte, body)
        }

        private fun writePacket(firstByte: Int, body: ByteArray) {
            output.write(firstByte)
            writeRemainingLength(output, body.size)
            if (body.isNotEmpty()) {
                output.write(body)
            }
            output.flush()
        }

        override fun close() {
            try {
                socket.close()
            } catch (_: Exception) {
                // Ignore close failures
            }
        }
    }

    private fun parsePublishPacket(firstByte: Int, body: ByteArray): Pair<String, String>? {
        if (body.size < 2) return null
        val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        if (2 + topicLen > body.size) return null
        val topic = String(body, 2, topicLen, Charsets.UTF_8)
        val qos = (firstByte shr 1) and 0x03
        val payloadOffset = 2 + topicLen + if (qos > 0) 2 else 0
        if (payloadOffset > body.size) return null
        val payload = String(body, payloadOffset, body.size - payloadOffset, Charsets.UTF_8)
        return topic to payload
    }

    private fun requireCredentials(credentials: LeproCredentials) {
        if (!credentials.isConfigured) {
            throw LeproApiException(
                endpoint = "config",
                detail = "Missing Lepro email or password",
                message = "Configure your Lepro email and password in Lepro Settings first."
            )
        }
    }

    private fun resolveExpiryMillis(dataObj: JSONObject): Long {
        val nowMillis = System.currentTimeMillis()
        val nowSeconds = nowMillis / 1000L
        val rawExpire = listOf("expire", "expireTime", "expiresAt", "expires_at", "expiresIn", "expires_in")
            .firstNotNullOfOrNull { key ->
                if (dataObj.has(key) && !dataObj.isNull(key)) {
                    when (val raw = dataObj.opt(key)) {
                        is Number -> raw.toLong()
                        is String -> raw.trim().toLongOrNull()
                        else -> null
                    }
                } else {
                    null
                }
            }
        return when {
            rawExpire == null || rawExpire <= 0L -> nowMillis + DEFAULT_TOKEN_TTL_MILLIS
            rawExpire > 10_000_000_000L -> rawExpire // Already epoch milliseconds
            rawExpire > nowSeconds + 60L -> rawExpire * 1000L // Epoch seconds
            else -> nowMillis + (rawExpire * 1000L).coerceAtLeast(300_000L) // Relative seconds
        }
    }

    private fun extractJsonArray(data: Any?, vararg candidateKeys: String): JSONArray = when (data) {
        is JSONArray -> data
        is JSONObject -> {
            var found: JSONArray? = null
            for (key in candidateKeys) {
                val arr = data.optJSONArray(key)
                if (arr != null) {
                    found = arr
                    break
                }
            }
            found ?: JSONArray()
        }
        else -> JSONArray()
    }

    private fun parseNullableInt(raw: Any?): Int? = when (raw) {
        is Boolean -> if (raw) 1 else 0
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    private fun persistentMac(email: String): String {
        val hex = sha256Hex(email.trim().lowercase(Locale.US))
        return "02:${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}:${hex.substring(6, 8)}:${hex.substring(8, 10)}"
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val DEFAULT_HOST = "api-eu-iot.lepro.com"
        const val DEFAULT_BASE_URL = "https://$DEFAULT_HOST"
        private const val DEFAULT_MQTT_PORT = 8883
        private const val APP_NAME = "Lepro"
        private const val APP_VERSION = "1.0.9.269"
        private const val DEFAULT_LANGUAGE = "en"

        private const val DEFAULT_TOKEN_TTL_MILLIS = 24L * 60L * 60L * 1000L
        private const val MQTT_CONNECT_TIMEOUT_MS = 15_000
        private const val MQTT_READ_TIMEOUT_MS = 8_000
        private const val STATE_QUERY_WINDOW_MILLIS = 1_800L

        private const val MQTT_CONNECT = 0x10
        private const val MQTT_CONNACK = 0x20
        private const val MQTT_PUBLISH = 0x30
        private const val MQTT_SUBSCRIBE = 0x82
        private const val MQTT_PINGREQ = 0xC0
        private const val MQTT_PINGRESP = 0xD0
        private const val MQTT_DISCONNECT = 0xE0

        private val AUTH_ERROR_CODES = setOf(-202, -203, -204, -205, -900, 401, 1001, 1002)
        private val SUPPORTED_DEVICE_TYPES = setOf(1, 2)
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        // Public Lepro Android app MQTT client key (used when /user/profile returns root+cert without a per-user key).
        private val DEFAULT_LEPRO_MQTT_KEY_B64 = listOf(
            "MIIEpAIBAAKCAQEAu5ts66TdtCvDsFx/hJTnBqvRjktDVYrzAtPNoQZ9PNes+ekz",
            "sEggRz5BakeKCH2HRcmv927x/4nMAEnbUoTxQevGkPYEQduoC3SdH+/xH8fao3Mn",
            "ows5HdPsVllFWr50IQRLv+HqMGgLhrgPjK576XGkvplP6YabHj3RLZm4nzzR7Pmr",
            "NBWIE/RqN/dTOYiHqkIdQVB31N3xVJZePz2ckD30s0BSjygTNat4+HJy0325QJXn",
            "sGFpyKdsHKP7mmER27Ipaxo8qFR0ziy/JnvE+P88xVo00EadJifpD4G+lznAdyos",
            "yDybJldVMM0MecVCV5hrelpWWjsG9cK+PHQajQIDAQABAoIBAQCoF7qf6Dg9Fnlf",
            "q4EV6dSVxZ0dQZIzMyxJfDzh6k6MFTKHOMt3RyikrMMv1ql2sgJiJTPlHyL1MyH1",
            "oDdC2JrR1c80Uzm9SHJo0TN3SiVhtE/R43vAOm4Sq682LwZVKBAlBRRZ+LE8bfzl",
            "2EUWZ7/eilRx8iwHsPOLRRgHI5SoFuw/3VdEwWP38f3vIwvyluTHA+p/Cg/796SM",
            "xcaXpKiQHYBWR+YwXSsJ4P/bdzGiQdzj0gwQQCXu3Q9R0ALXS/YZ/03kkSCri4Yh",
            "aJsojFfeo/T0tEY2VnEbMD+I8rCL0uO2MGIyiAaifn3teC0DbgKN++BG71G9Zs01",
            "v00r/XQBAoGBAO9oZOGKc4/uwLTCgjXWVOB4kprrTqAEx34/kkbJfa4awjMqlLdk",
            "73IOl98ugdzTNzIRjTh/sFjZbZhkAT3PSOPo7lr+Sf1ppjFbLw6ptRxrTkn3IdZ8",
            "a5XbTcIPFGrDD6jP8eZbtRbw+gMDOXIVewoHPC/+U/eHDCbQkmkv2Z7ZAoGBAMib",
            "+hw+PgreX/o7atABQPGzh/Oa1dT/EbQ2u3ZWc1cAISR/2GdwzGPgkl9ZiLvWMriv",
            "UUyvu0sLZM3MB8u2YevvLw4GRznRh/X3CtF58/9H0KvTwqUDO9DOixLNbTdgE9e3",
            "35SJXP7uVPLXQ2i+2nJeCf/DG1QqsCeW1aNnhHDVAoGBAOGHrJEzxk2vEua13cgt",
            "0uNrcmByjyz7k5sA9CGvKrBbENr2oAZsFY2S5csfmsKWTwbhtfGliFEK8s1+WBUM",
            "MpRRGEmsB7OsVR1l0tyzTqQpCiVvo/bUWt1fLM9FOWyhuRzEWBM0DVJBTKSN4w3v",
            "4mq+ChsEMcGa/P2LuoFQzGdxAoGAVLHtnYD1xrbuBIKTbPAqkCEA8+tZ/gwWWGSH",
            "LsX++is20uca4UkxMbW9dn4hiVQ8o9Z414yV4XAVBgHvBKWin+6iiiRCa/m3kjPT",
            "oG8BgbS7N+A2nF5KIbUh6DVMuAVbO0cJIPgBiCvtN32EmzOAnKpxREcGQbmoF37K",
            "AawRsWUCgYAjfwASddb08M8zAwviw3YdZz0D3th4zTX8A4bWBttRLn5P7uy36EMy",
            "PX/nHG6iFY7x2p7c5GBu9FRtl+RigZbzjTGonqACteXk6/N2+Dquka3mJxRVbEC9",
            "5JEj/I94nQuipbkOLCoUOcJu12VZsubKbRTNGfVt2i61/0OdoTUyxw=="
        ).joinToString("")

        private val defaultHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()
        }

        private fun writeUtf8(out: OutputStream, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            out.write((bytes.size shr 8) and 0xFF)
            out.write(bytes.size and 0xFF)
            out.write(bytes)
        }

        private fun writeRemainingLength(out: OutputStream, length: Int) {
            var x = length
            do {
                var encodedByte = x % 128
                x /= 128
                if (x > 0) {
                    encodedByte = encodedByte or 0x80
                }
                out.write(encodedByte)
            } while (x > 0)
        }

        private fun readRemainingLength(input: InputStream): Int {
            var multiplier = 1
            var value = 0
            var count = 0
            while (true) {
                val encodedByte = input.read()
                if (encodedByte < 0) {
                    throw EOFException("Unexpected EOF reading MQTT remaining length")
                }
                value += (encodedByte and 0x7F) * multiplier
                if ((encodedByte and 0x80) == 0) {
                    return value
                }
                multiplier *= 128
                count++
                if (count > 3) {
                    throw IOException("Malformed MQTT remaining length")
                }
            }
        }
    }
}
