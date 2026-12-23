package com.example.aibutlerbrian.tuya

import kotlinx.coroutines.CancellationException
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

data class TuyaDeviceFunction(
    val code: String,
    val type: String = "",
    val values: String = ""
)

data class TuyaIrKey(
    val key: String,
    val keyId: Int?,
    val keyName: String,
    val standardKey: Boolean = true
)

data class TuyaIrRemoteInfo(
    val infraredId: String,
    val categoryId: Int?,
    val remoteIndex: Int?,
    val keys: List<TuyaIrKey>
) {
    fun resolvePowerKey(turnOn: Boolean): TuyaIrKey? {
        if (keys.isEmpty()) return null

        val specificTargets = if (turnOn) {
            listOf("poweron", "turnon", "lighton", "switchon", "on", "open", "开", "打开")
        } else {
            listOf("poweroff", "turnoff", "lightoff", "switchoff", "off", "close", "关", "关闭")
        }
        val toggleTargets = listOf("power", "powertoggle", "powerswitch", "switch", "keypower", "电源", "开关")

        fun normalizedCandidates(k: TuyaIrKey): List<String> =
            listOf(k.key, k.keyName)
                .map { it.lowercase(Locale.UK).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "") }
                .filter { it.isNotEmpty() }

        for (target in specificTargets) {
            keys.firstOrNull { item ->
                normalizedCandidates(item).any { it == target }
            }?.let { return it }
        }

        for (target in toggleTargets) {
            keys.firstOrNull { item ->
                normalizedCandidates(item).any { it == target }
            }?.let { return it }
        }

        val forbidden = if (turnOn) "off" else "on"
        keys.firstOrNull { item ->
            normalizedCandidates(item).any { cand ->
                (cand.contains("power") || cand.contains("switch")) && !cand.contains(forbidden)
            }
        }?.let { return it }

        keys.firstOrNull { item ->
            normalizedCandidates(item).any { cand ->
                cand.contains("power") || cand.contains("switch")
            }
        }?.let { return it }

        return keys.firstOrNull()
    }

    fun resolveChannelKey(up: Boolean): TuyaIrKey? {
        if (keys.isEmpty()) return null

        fun normalizeKeyToken(raw: String): String = raw
            .lowercase(Locale.UK)
            .replace("+", "plus")
            .replace("-", "minus")
            .replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "")

        fun normalizedCandidates(k: TuyaIrKey): List<String> =
            listOf(k.key, k.keyName)
                .map(::normalizeKeyToken)
                .filter { it.isNotEmpty() }

        val exactTargets = if (up) {
            listOf(
                "channelup", "channelplus", "chup", "chplus", "progup", "progplus",
                "programup", "programplus", "pup", "pplus", "keychannelup", "频道plus", "频道加"
            )
        } else {
            listOf(
                "channeldown", "channelminus", "chdown", "chminus", "progdown", "progminus",
                "programdown", "programminus", "pdown", "pminus", "keychanneldown", "频道minus", "频道减"
            )
        }

        for (target in exactTargets) {
            keys.firstOrNull { item ->
                normalizedCandidates(item).any { it == target }
            }?.let { return it }
        }

        val dirTokens = if (up) {
            listOf("up", "plus", "next", "add", "加")
        } else {
            listOf("down", "minus", "prev", "sub", "减")
        }
        val forbiddenTokens = if (up) {
            listOf("down", "minus", "prev", "vol")
        } else {
            listOf("up", "plus", "next", "vol")
        }

        return keys.firstOrNull { item ->
            normalizedCandidates(item).any { cand ->
                val isChannel = cand.contains("channel") ||
                    cand.startsWith("ch") ||
                    cand.contains("prog") ||
                    cand.contains("频道")
                val hasDir = dirTokens.any { cand.contains(it) }
                val hasForbidden = forbiddenTokens.any { cand.contains(it) }
                isChannel && hasDir && !hasForbidden
            }
        }
    }

    fun resolveColorKey(colorName: String): TuyaIrKey? {
        if (keys.isEmpty()) return null
        val target = colorName.lowercase(Locale.UK).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "")
        if (target.isEmpty()) return null

        val aliases = when (target) {
            "blue" -> listOf("blue", "colorblue", "colourblue", "b", "蓝", "蓝色")
            "red" -> listOf("red", "colorred", "colourred", "r", "红", "红色")
            "green" -> listOf("green", "colorgreen", "colourgreen", "g", "绿", "绿色")
            "white" -> listOf("white", "colorwhite", "colourwhite", "w", "白", "白色")
            else -> listOf(target)
        }

        fun normalizedCandidates(k: TuyaIrKey): List<String> =
            listOf(k.key, k.keyName)
                .map { it.lowercase(Locale.UK).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "") }
                .filter { it.isNotEmpty() }

        for (alias in aliases) {
            keys.firstOrNull { item ->
                normalizedCandidates(item).any { it == alias }
            }?.let { return it }
        }

        return keys.firstOrNull { item ->
            normalizedCandidates(item).any { cand -> cand.contains(target) }
        }
    }
}

data class TuyaScene(
    val id: String,
    val homeId: String,
    val name: String,
)

data class TuyaHsvColor(
    val h: Int,
    val s: Int,
    val v: Int,
)

data class TuyaDevice(
    val id: String,
    val name: String,
    val category: String,
    val productName: String,
    val online: Boolean,
    val status: List<TuyaStatusItem>,
    val functions: List<TuyaDeviceFunction> = emptyList(),
    val isSubDevice: Boolean = false,
    val gatewayId: String? = null,
    val infraredHubId: String? = null,
    val irRemoteInfo: TuyaIrRemoteInfo? = null
) {
    val hasSwitchLed: Boolean
        get() = functions.any { it.code.equals("switch_led", ignoreCase = true) } ||
            status.any { it.code.equals("switch_led", ignoreCase = true) }

    val explicitSwitchCode: String?
        get() = findSwitchCodeInFunctions() ?: findSwitchCodeInStatus()

    private fun findSwitchCodeInFunctions(): String? {
        for (preferred in PREFERRED_POWER_CODES) {
            functions.firstOrNull { it.code.equals(preferred, ignoreCase = true) }?.let {
                return it.code
            }
        }
        return functions.firstOrNull { fn ->
            val lower = fn.code.lowercase(Locale.UK)
            (lower.startsWith("switch") || lower == "power_switch") &&
                (fn.type.isBlank() || fn.type.equals("Boolean", ignoreCase = true))
        }?.code ?: functions.firstOrNull { fn ->
            val lower = fn.code.lowercase(Locale.UK)
            lower.startsWith("switch") || lower == "power_switch"
        }?.code
    }

    private fun findSwitchCodeInStatus(): String? {
        for (preferred in PREFERRED_POWER_CODES) {
            status.firstOrNull { it.code.equals(preferred, ignoreCase = true) }?.let {
                return it.code
            }
        }
        return status.firstOrNull {
            it.code.startsWith("switch", ignoreCase = true) && it.value is Boolean
        }?.code
    }

    val isRawHub: Boolean
        get() {
            if (isSubDevice) return false
            val cat = category.lowercase(Locale.UK)
            val prod = productName.lowercase(Locale.UK)
            return cat in RAW_HUB_CATEGORIES || prod.contains("s06-t1-3s")
        }

    val isNonLightAppliance: Boolean
        get() = category.lowercase(Locale.UK) in NON_LIGHT_APPLIANCE_CATEGORIES

    val isIrLightDevice: Boolean
        get() {
            if (isRawHub || isNonLightAppliance) return false
            if (irRemoteInfo != null) return true
            val cat = category.lowercase(Locale.UK)
            if (cat in IR_LIGHT_CATEGORIES) return true
            if (cat.startsWith("infrared_") || cat.startsWith("ir_")) return true
            if (isSubDevice && !hasSwitchLed) return true
            if (!hasSwitchLed && infraredHubId != null && explicitSwitchCode == null) return true
            return false
        }

    val usesInfraredApi: Boolean
        get() {
            if (isRawHub || hasSwitchLed) return false
            val hubId = infraredHubId ?: return false
            if (hubId.isBlank()) return false
            val hasIrKeys = irRemoteInfo?.keys?.isNotEmpty() == true
            return hasIrKeys || (isIrLightDevice && explicitSwitchCode == null)
        }

    val switchCode: String?
        get() = explicitSwitchCode ?: when {
            category.lowercase(Locale.UK) in LIGHT_CATEGORIES -> "switch_led"
            isIrLightDevice -> "power"
            else -> null
        }

    val canTogglePower: Boolean
        get() = usesInfraredApi || switchCode != null

    fun powerCommandValue(code: String, turnOn: Boolean): Any {
        val fn = functions.firstOrNull { it.code.equals(code, ignoreCase = true) }
            ?: return turnOn
        return when (fn.type.lowercase(Locale.UK)) {
            "boolean", "" -> turnOn
            "integer" -> if (turnOn) 1 else 0
            "enum", "string" -> resolveEnumPowerValue(fn.values, turnOn) ?: turnOn
            else -> turnOn
        }
    }

    val isOn: Boolean
        get() {
            val code = switchCode ?: "power"
            val raw = status.firstOrNull { it.code.equals(code, ignoreCase = true) }?.value
            return when (raw) {
                is Boolean -> raw
                is Number -> raw.toInt() != 0
                is String -> raw.equals("true", ignoreCase = true) ||
                    raw.equals("on", ignoreCase = true) ||
                    raw.equals("power_on", ignoreCase = true) ||
                    raw == "1"
                else -> false
            }
        }

    val brightnessCode: String?
        get() {
            if (usesInfraredApi) return null
            val codes = (functions.map { it.code } + status.map { it.code }).toSet()
            return when {
                "bright_value_v2" in codes -> "bright_value_v2"
                "bright_value" in codes -> "bright_value"
                else -> null
            }
        }

    val colourCode: String?
        get() {
            if (usesInfraredApi) return null
            val codes = (functions.map { it.code } + status.map { it.code }).toSet()
            return when {
                "colour_data_v2" in codes -> "colour_data_v2"
                "colour_data" in codes -> "colour_data"
                else -> null
            }
        }

    val hasWorkMode: Boolean
        get() = functions.any { it.code.equals("work_mode", ignoreCase = true) } ||
            status.any { it.code.equals("work_mode", ignoreCase = true) }

    val workMode: String?
        get() = status.firstOrNull { it.code.equals("work_mode", ignoreCase = true) }
            ?.value?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    val supportedWorkModes: Set<String>
        get() {
            val fn = functions.firstOrNull { it.code.equals("work_mode", ignoreCase = true) }
                ?: return emptySet()
            return parseEnumRange(fn.values).map { it.lowercase(Locale.UK) }.toSet()
        }

    val supportsMusicMode: Boolean
        get() = "music" in supportedWorkModes

    val sceneCode: String?
        get() {
            if (usesInfraredApi) return null
            val codes = (functions.map { it.code } + status.map { it.code }).toSet()
            return when {
                "scene_data_v2" in codes -> "scene_data_v2"
                "scene_data" in codes -> "scene_data"
                else -> null
            }
        }

    val supportsSceneMode: Boolean
        get() = "scene" in supportedWorkModes || sceneCode != null

    val tempCode: String?
        get() {
            if (usesInfraredApi) return null
            val codes = (functions.map { it.code } + status.map { it.code }).toSet()
            return when {
                "temp_value_v2" in codes -> "temp_value_v2"
                "temp_value" in codes -> "temp_value"
                else -> null
            }
        }

    val tempRaw: Int?
        get() {
            val code = tempCode ?: return null
            val raw = status.firstOrNull { it.code == code }?.value
            return when (raw) {
                is Number -> raw.toInt()
                is String -> raw.toIntOrNull()
                else -> null
            }
        }

    val tempRange: IntRange
        get() {
            val code = tempCode
            if (code != null) {
                val fn = functions.firstOrNull { it.code == code }
                val parsedRange = parseIntegerRange(fn?.values.orEmpty())
                if (parsedRange != null) return parsedRange
            }
            return when {
                code == "temp_value_v2" -> 0..1000
                (tempRaw ?: 0) > 255 -> 0..1000
                code == "temp_value" -> 0..255
                else -> 0..1000
            }
        }

    val tempPercent: Int
        get() {
            val raw = tempRaw ?: return 50
            val range = tempRange
            val span = (range.last - range.first).coerceAtLeast(1)
            val ratio = ((raw - range.first).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            return (ratio * 100f).roundToInt().coerceIn(0, 100)
        }

    fun percentToRawTemp(percent: Int): Int {
        val clamped = percent.coerceIn(0, 100)
        val range = tempRange
        val span = (range.last - range.first).coerceAtLeast(1)
        return (range.first + (clamped / 100f) * span).roundToInt().coerceIn(range.first, range.last)
    }

    val colourHsv: TuyaHsvColor?
        get() {
            val code = colourCode ?: return null
            val raw = status.firstOrNull { it.code == code }?.value ?: return null
            if (raw is TuyaHsvColor) return raw
            val obj = when (raw) {
                is JSONObject -> raw
                is String -> try {
                    if (raw.trim().startsWith("{")) JSONObject(raw) else null
                } catch (_: Exception) {
                    null
                }
                else -> null
            } ?: return null
            val h = obj.optInt("h", 0).coerceIn(0, 360)
            val sRaw = obj.optInt("s", if (code == "colour_data_v2") 1000 else 255)
            val vRaw = obj.optInt("v", if (code == "colour_data_v2") 1000 else 255)
            return if (code == "colour_data_v2") {
                TuyaHsvColor(h = h, s = sRaw.coerceIn(0, 1000), v = vRaw.coerceIn(10, 1000))
            } else {
                TuyaHsvColor(
                    h = h,
                    s = (sRaw * 1000.0 / 255.0).roundToInt().coerceIn(0, 1000),
                    v = (vRaw * 1000.0 / 255.0).roundToInt().coerceIn(10, 1000),
                )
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
        get() {
            val code = brightnessCode
            if (code != null) {
                val fn = functions.firstOrNull { it.code == code }
                val parsedRange = parseIntegerRange(fn?.values.orEmpty())
                if (parsedRange != null) return parsedRange
            }
            return when {
                code == "bright_value_v2" -> 10..1000
                (brightnessRaw ?: 0) > 255 -> 10..1000
                code == "bright_value" -> 25..255
                else -> 10..1000
            }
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
        get() {
            if (isRawHub || isNonLightAppliance) return false
            return category.lowercase(Locale.UK) in LIGHT_CATEGORIES ||
                isIrLightDevice ||
                usesInfraredApi ||
                explicitSwitchCode != null ||
                brightnessCode != null
        }

    fun withUpdatedStatus(code: String, value: Any): TuyaDevice {
        val updated = status.toMutableList()
        val idx = updated.indexOfFirst { it.code.equals(code, ignoreCase = true) }
        if (idx >= 0) {
            updated[idx] = TuyaStatusItem(code, value)
        } else {
            updated.add(TuyaStatusItem(code, value))
        }
        return copy(status = updated)
    }

    val effectiveBrightnessPercent: Int
        get() {
            val hsv = colourHsv
            return if (workMode.equals("colour", ignoreCase = true) && hsv != null) {
                ((hsv.v - 10) * 99.0 / 990.0 + 1.0).roundToInt().coerceIn(1, 100)
            } else {
                brightnessPercent
            }
        }

    fun withUpdatedColourHsv(hue: Int, saturation: Int, brightnessPercent: Int): TuyaDevice {
        val code = colourCode ?: return withUpdatedPowerState(true)
        val clampedHue = hue.coerceIn(0, 360)
        val clampedSat = saturation.coerceIn(0, 1000)
        val clampedBright = brightnessPercent.coerceIn(1, 100)
        val vRaw = (10 + ((clampedBright - 1) * 990.0 / 99.0)).roundToInt().coerceIn(10, 1000)
        var updated = withUpdatedPowerState(true)
            .withUpdatedStatus(code, TuyaHsvColor(h = clampedHue, s = clampedSat, v = vRaw))
        if (hasWorkMode) {
            updated = updated.withUpdatedStatus("work_mode", "colour")
        }
        return updated
    }

    fun withUpdatedPowerState(turnOn: Boolean): TuyaDevice {
        val code = switchCode ?: "power"
        val value = if (usesInfraredApi) turnOn else powerCommandValue(code, turnOn)
        return withUpdatedStatus(code, value)
    }

    companion object {
        val PREFERRED_POWER_CODES = listOf(
            "switch_led",
            "switch_1",
            "switch",
            "power"
        )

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

        val IR_LIGHT_CATEGORIES = setOf(
            "infrared_light",
            "infrared_lamp",
            "infrared_diy",
            "ir_light",
            "qt",    // Other / DIY virtual IR device
            "ykq"    // Virtual IR remote light
        )

        val RAW_HUB_CATEGORIES = setOf(
            "wnykq", // Universal IR remote hub (e.g. S06-T1-3S)
            "wg2",   // Gateway / hub
            "wfcon"  // Wi-Fi connector / bridge
        )

        val NON_LIGHT_APPLIANCE_CATEGORIES = setOf(
            "hwkt",               // IR air conditioner
            "infrared_ac",        // IR air conditioner
            "infrared_tv",        // IR television
            "infrared_stb",       // IR set-top box
            "infrared_fan",       // IR fan
            "infrared_dvd",       // IR DVD player
            "infrared_projector", // IR projector
            "infrared_audio",     // IR audio
            "infrared_air_purifier",
            "infrared_water_heater",
            "kt"                  // Air conditioner
        )

        private val RANGE_ARRAY_REGEX = Regex(""""range"\s*:\s*\[([^\]]*)]""")
        private val QUOTED_TOKEN_REGEX = Regex(""""([^"]+)"""")

        private fun parseEnumRange(valuesJson: String): List<String> {
            if (valuesJson.isBlank()) return emptyList()
            val jsonRange = try {
                JSONObject(valuesJson).optJSONArray("range")
            } catch (_: Throwable) {
                null
            }
            if (jsonRange != null) {
                return buildList {
                    for (i in 0 until jsonRange.length()) {
                        val v = jsonRange.optString(i).trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
            }
            val match = RANGE_ARRAY_REGEX.find(valuesJson) ?: return emptyList()
            return QUOTED_TOKEN_REGEX.findAll(match.groupValues[1])
                .map { it.groupValues[1].trim() }
                .filter { it.isNotEmpty() }
                .toList()
        }

        private fun resolveEnumPowerValue(valuesJson: String, turnOn: Boolean): String? {
            val candidates = parseEnumRange(valuesJson)
            if (candidates.isEmpty()) return null
            val preferredTargets = if (turnOn) {
                listOf("on", "power_on", "turn_on", "open", "true", "1")
            } else {
                listOf("off", "power_off", "turn_off", "close", "false", "0")
            }
            for (target in preferredTargets) {
                candidates.firstOrNull { it.equals(target, ignoreCase = true) }?.let { return it }
            }
            return if (candidates.size == 1) candidates.first() else null
        }

        private fun parseIntegerRange(valuesJson: String): IntRange? {
            if (valuesJson.isBlank()) return null
            return try {
                val obj = JSONObject(valuesJson)
                if (obj.has("min") && obj.has("max")) {
                    val min = obj.optInt("min")
                    val max = obj.optInt("max")
                    if (max > min) min..max else null
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class TuyaConnectionTestResult(
    val deviceCount: Int,
    val lightCount: Int,
    val irLightCount: Int = 0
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

    fun resolveBaseUrl(credentials: TuyaCredentials): String {
        if (baseUrl != DEFAULT_BASE_URL) return baseUrl
        val uid = credentials.cleanUserUid.lowercase(Locale.UK)
        return when {
            uid.startsWith("us") || uid.startsWith("az") -> "https://openapi.tuyaus.com"
            uid.startsWith("cn") -> "https://openapi.tuyacn.com"
            uid.startsWith("in") -> "https://openapi.tuyain.com"
            else -> DEFAULT_BASE_URL
        }
    }

    fun activeEndpointHost(credentials: TuyaCredentials): String {
        return resolveBaseUrl(credentials)
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
    }

    private fun fullEndpointUrl(path: String, credentials: TuyaCredentials): String {
        val cleanPath = if (path.startsWith("/")) path else "/$path"
        val effectiveBase = resolveBaseUrl(credentials).trimEnd('/')
        return "$effectiveBase$cleanPath"
    }

    suspend fun getAccessToken(
        credentials: TuyaCredentials,
        forceRefresh: Boolean = false
    ): String {
        val cleanCreds = credentials.trimmed()
        requireCredentials(cleanCreds, requireUid = false)
        return tokenMutex.withLock {
            val now = System.currentTimeMillis()
            val existing = cachedToken
            if (
                !forceRefresh &&
                existing != null &&
                existing.accessId == cleanCreds.accessId &&
                existing.accessSecret == cleanCreds.accessSecret &&
                now < existing.expireAtMillis
            ) {
                return@withLock existing.accessToken
            }

            val root = executeSignedRequest(
                method = "GET",
                path = "/v1.0/token",
                queryParams = mapOf("grant_type" to "1"),
                body = "",
                credentials = cleanCreds,
                accessToken = null
            )
            val result = root.optJSONObject("result")
                ?: throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Missing result in token response",
                    endpoint = fullEndpointUrl("/v1.0/token", cleanCreds),
                    message = "Tuya token response missing result object."
                )

            val token = result.optString("access_token")
            if (token.isBlank()) {
                throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Empty access_token",
                    endpoint = fullEndpointUrl("/v1.0/token", cleanCreds),
                    message = "Tuya returned an empty access_token."
                )
            }
            val expireSeconds = result.optLong("expire_time", 7200L)
            val ttlMillis = ((expireSeconds - TOKEN_EXPIRY_BUFFER_SECONDS).coerceAtLeast(30L)) * 1000L
            cachedToken = CachedToken(
                accessId = cleanCreds.accessId,
                accessSecret = cleanCreds.accessSecret,
                accessToken = token,
                expireAtMillis = System.currentTimeMillis() + ttlMillis
            )
            token
        }
    }

    suspend fun getUserDevices(
        credentials: TuyaCredentials,
        refreshStatuses: Boolean = true,
        fetchFunctions: Boolean = true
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
                val gatewayId = obj.optString("gateway_id")
                    .ifBlank { obj.optString("parent_id") }
                    .trim()
                    .ifBlank { null }
                add(
                    TuyaDevice(
                        id = id,
                        name = obj.optString("name").ifBlank { "Device $id" },
                        category = obj.optString("category"),
                        productName = obj.optString("product_name"),
                        online = obj.optBoolean("online", false),
                        status = parseStatusArray(obj.optJSONArray("status")),
                        isSubDevice = obj.optBoolean("sub", false),
                        gatewayId = gatewayId
                    )
                )
            }
        }

        if (rawDevices.isEmpty()) {
            return rawDevices
        }

        val primaryIrHubId = rawDevices.firstOrNull {
            !it.isSubDevice && (
                it.category.equals("wnykq", ignoreCase = true) ||
                    it.productName.contains("S06-T1-3S", ignoreCase = true)
                )
        }?.id ?: rawDevices.firstOrNull { it.isRawHub }?.id

        return coroutineScope {
            rawDevices.map { device ->
                async {
                    if (device.isRawHub) {
                        return@async device
                    }

                    val functionsDeferred = if (fetchFunctions) {
                        async {
                            runCatching { getDeviceFunctions(credentials, device.id) }.getOrNull()
                        }
                    } else {
                        null
                    }
                    val statusDeferred = if (refreshStatuses) {
                        async {
                            runCatching { getDeviceStatus(credentials, device.id) }.getOrNull()
                        }
                    } else {
                        null
                    }

                    val liveFunctions = functionsDeferred?.await()
                    val liveStatus = statusDeferred?.await()
                    val enriched = device.copy(
                        status = if (!liveStatus.isNullOrEmpty()) liveStatus else device.status,
                        functions = liveFunctions ?: device.functions
                    )

                    val resolvedHubId = enriched.gatewayId ?: primaryIrHubId
                    val shouldFetchIrKeys = resolvedHubId != null &&
                        !enriched.hasSwitchLed &&
                        !enriched.isNonLightAppliance

                    if (shouldFetchIrKeys) {
                        val irInfo = runCatching {
                            getInfraredRemoteKeys(credentials, resolvedHubId!!, enriched.id)
                        }.getOrNull()
                        enriched.copy(
                            infraredHubId = resolvedHubId,
                            irRemoteInfo = irInfo
                        )
                    } else {
                        enriched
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

    suspend fun getDeviceFunctions(
        credentials: TuyaCredentials,
        deviceId: String
    ): List<TuyaDeviceFunction> {
        requireCredentials(credentials, requireUid = false)
        val root = executeAuthorizedRequest(
            method = "GET",
            path = "/v1.0/iot-03/devices/$deviceId/functions",
            credentials = credentials
        )
        val functionsArray = extractArray(root.opt("result"), "functions", "list")
        return parseFunctionsArray(functionsArray)
    }

    suspend fun getInfraredRemoteKeys(
        credentials: TuyaCredentials,
        infraredId: String,
        remoteId: String
    ): TuyaIrRemoteInfo {
        requireCredentials(credentials, requireUid = false)
        val path = "/v2.0/infrareds/$infraredId/remotes/$remoteId/keys"
        val root = executeAuthorizedRequest(
            method = "GET",
            path = path,
            credentials = credentials
        )
        val resultObj = root.optJSONObject("result")
        val categoryId = resultObj?.takeIf {
            it.has("category_id") && !it.isNull("category_id")
        }?.optInt("category_id")
        val remoteIndex = resultObj?.takeIf {
            it.has("remote_index") && !it.isNull("remote_index")
        }?.optInt("remote_index")
        val keyArray = extractArray(root.opt("result"), "key_list", "keys", "list")
        val keys = buildList {
            for (index in 0 until keyArray.length()) {
                val item = keyArray.optJSONObject(index) ?: continue
                val key = item.optString("key").trim()
                val keyId = if (item.has("key_id") && !item.isNull("key_id")) {
                    when (val raw = item.opt("key_id")) {
                        is Number -> raw.toInt()
                        is String -> raw.trim().toIntOrNull()
                        else -> null
                    }
                } else {
                    null
                }
                val keyName = item.optString("key_name").trim().ifBlank { key }
                val standardKey = item.optBoolean("standard_key", true)
                if (key.isNotEmpty() || keyId != null || keyName.isNotEmpty()) {
                    add(
                        TuyaIrKey(
                            key = key,
                            keyId = keyId,
                            keyName = keyName,
                            standardKey = standardKey
                        )
                    )
                }
            }
        }
        return TuyaIrRemoteInfo(
            infraredId = infraredId,
            categoryId = categoryId,
            remoteIndex = remoteIndex,
            keys = keys
        )
    }

    suspend fun sendInfraredCommand(
        credentials: TuyaCredentials,
        infraredId: String,
        remoteId: String,
        categoryId: Int?,
        remoteIndex: Int?,
        irKey: TuyaIrKey?,
        fallbackKey: String = "Power"
    ): Boolean {
        requireCredentials(credentials, requireUid = false)
        val path = "/v2.0/infrareds/$infraredId/remotes/$remoteId/command"
        val payloadObj = JSONObject()
        if (categoryId != null) {
            payloadObj.put("category_id", categoryId)
        }
        if (remoteIndex != null) {
            payloadObj.put("remote_index", remoteIndex)
        }
        if (irKey != null) {
            if (irKey.key.isNotBlank()) {
                payloadObj.put("key", irKey.key)
            }
            if (irKey.keyId != null) {
                payloadObj.put("key_id", irKey.keyId)
            }
            if (irKey.key.isBlank() && irKey.keyId == null && irKey.keyName.isNotBlank()) {
                payloadObj.put("key", irKey.keyName)
            }
        } else {
            payloadObj.put("key", fallbackKey)
        }

        val root = executeAuthorizedRequest(
            method = "POST",
            path = path,
            body = payloadObj.toString(),
            credentials = credentials
        )
        verifyCommandResult(root, path)
        return true
    }

    suspend fun sendDeviceCommands(
        credentials: TuyaCredentials,
        deviceId: String,
        commands: List<TuyaCommand>
    ): Boolean {
        requireCredentials(credentials, requireUid = false)
        val path = "/v1.0/iot-03/devices/$deviceId/commands"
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
            path = path,
            body = payload,
            credentials = credentials
        )
        verifyCommandResult(root, path)
        return true
    }

    suspend fun setDevicePower(
        credentials: TuyaCredentials,
        deviceId: String,
        switchCode: String,
        isOn: Boolean,
        commandValue: Any = isOn
    ): Boolean = sendDeviceCommands(
        credentials = credentials,
        deviceId = deviceId,
        commands = listOf(TuyaCommand(code = switchCode, value = commandValue))
    )

    suspend fun toggleDevicePower(
        credentials: TuyaCredentials,
        device: TuyaDevice,
        turnOn: Boolean
    ): Boolean {
        if (device.usesInfraredApi) {
            val hubId = device.infraredHubId
                ?: throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Missing IR blaster hub ID",
                    endpoint = "/v2.0/infrareds/{infrared_id}/remotes/${device.id}/command",
                    message = "Cannot control ${device.name}: IR blaster hub (wnykq) not found."
                )
            val remoteInfo = device.irRemoteInfo ?: runCatching {
                getInfraredRemoteKeys(credentials, hubId, device.id)
            }.getOrNull()

            val selectedKey = remoteInfo?.resolvePowerKey(turnOn)
            return sendInfraredCommand(
                credentials = credentials,
                infraredId = hubId,
                remoteId = device.id,
                categoryId = remoteInfo?.categoryId,
                remoteIndex = remoteInfo?.remoteIndex,
                irKey = selectedKey
            )
        }

        val switchCode = device.switchCode
            ?: throw TuyaApiException(
                code = null,
                tuyaMessage = "No supported power code found",
                endpoint = "/v1.0/iot-03/devices/${device.id}/commands",
                message = "${device.name} does not expose a supported power control (switch_led, switch_1, switch, or power)."
            )
        val commandValue = device.powerCommandValue(switchCode, turnOn)
        return setDevicePower(
            credentials = credentials,
            deviceId = device.id,
            switchCode = switchCode,
            isOn = turnOn,
            commandValue = commandValue
        )
    }

    private data class ResolvedTvIrTarget(
        val hubId: String,
        val tvRemote: TuyaDevice,
        val remoteInfo: TuyaIrRemoteInfo?,
    )

    private suspend fun findTvIrTarget(credentials: TuyaCredentials): ResolvedTvIrTarget {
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
                val gatewayId = obj.optString("gateway_id")
                    .ifBlank { obj.optString("parent_id") }
                    .trim()
                    .ifBlank { null }
                add(
                    TuyaDevice(
                        id = id,
                        name = obj.optString("name").ifBlank { "Device $id" },
                        category = obj.optString("category"),
                        productName = obj.optString("product_name"),
                        online = obj.optBoolean("online", false),
                        status = parseStatusArray(obj.optJSONArray("status")),
                        isSubDevice = obj.optBoolean("sub", false),
                        gatewayId = gatewayId
                    )
                )
            }
        }

        val primaryIrHubId = rawDevices.firstOrNull {
            !it.isSubDevice && (
                it.category.equals("wnykq", ignoreCase = true) ||
                    it.productName.contains("S06-T1-3S", ignoreCase = true)
                )
        }?.id ?: rawDevices.firstOrNull { it.isRawHub }?.id
            ?: error("No Tuya IR blaster hub found.")

        val tvRemote = rawDevices.firstOrNull {
            !it.isRawHub && it.category.equals("infrared_tv", ignoreCase = true)
        } ?: rawDevices.firstOrNull { device ->
            if (device.isRawHub || device.hasSwitchLed) return@firstOrNull false
            val lower = device.name.lowercase(Locale.UK)
            lower.contains("tv") || lower.contains("tcl") || lower.contains("television")
        } ?: error("No Tuya IR TV remote configured.")

        val hubId = tvRemote.gatewayId ?: primaryIrHubId
        val remoteInfo = try {
            getInfraredRemoteKeys(credentials, hubId, tvRemote.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return ResolvedTvIrTarget(
            hubId = hubId,
            tvRemote = tvRemote,
            remoteInfo = remoteInfo
        )
    }

    /**
     * Finds a configured Tuya IR TV remote (category `infrared_tv` or TV-named
     * virtual IR remote under the IR blaster hub) and fires its Power key via
     * Tuya Infrared v2.0.
     */
    suspend fun sendTvPowerViaIr(
        credentials: TuyaCredentials,
        turnOn: Boolean = false
    ): Result<String> = try {
        val target = findTvIrTarget(credentials)
        val powerKey = target.remoteInfo?.resolvePowerKey(turnOn)

        sendInfraredCommand(
            credentials = credentials,
            infraredId = target.hubId,
            remoteId = target.tvRemote.id,
            categoryId = target.remoteInfo?.categoryId,
            remoteIndex = target.remoteInfo?.remoteIndex,
            irKey = powerKey,
            fallbackKey = "Power"
        )
        val actionLabel = if (turnOn) "Power On" else "Power Off"
        Result.success("Sent Tuya IR TV $actionLabel to ${target.tvRemote.name}.")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    /**
     * Finds a configured Tuya IR TV remote and fires Channel Up / Channel Down
     * via Tuya Infrared v2.0.
     */
    suspend fun sendTvChannelViaIr(
        credentials: TuyaCredentials,
        up: Boolean
    ): Result<String> = try {
        val target = findTvIrTarget(credentials)
        val channelKey = target.remoteInfo?.resolveChannelKey(up)
        val fallbackKey = if (up) "ChannelUp" else "ChannelDown"

        sendInfraredCommand(
            credentials = credentials,
            infraredId = target.hubId,
            remoteId = target.tvRemote.id,
            categoryId = target.remoteInfo?.categoryId,
            remoteIndex = target.remoteInfo?.remoteIndex,
            irKey = channelKey,
            fallbackKey = fallbackKey
        )
        val dirLabel = if (up) "Channel Up" else "Channel Down"
        val keyDesc = channelKey?.key?.ifBlank { channelKey.keyName } ?: fallbackKey
        Result.success("Sent Tuya IR $dirLabel ($keyDesc) to ${target.tvRemote.name}.")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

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

    suspend fun setDeviceColourTemp(
        credentials: TuyaCredentials,
        device: TuyaDevice,
        tempPercent: Int,
        brightnessPercent: Int? = null,
        turnOn: Boolean = true
    ): Boolean {
        val tempCode = device.tempCode
            ?: throw TuyaApiException(
                code = null,
                tuyaMessage = "No colour temperature DP code",
                endpoint = "/v1.0/iot-03/devices/${device.id}/commands",
                message = "${device.name} does not expose colour temperature control."
            )
        val commands = buildList {
            val switchCode = device.switchCode
            if (turnOn && !switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            if (device.hasWorkMode) {
                add(TuyaCommand(code = "work_mode", value = "white"))
            }
            add(TuyaCommand(code = tempCode, value = device.percentToRawTemp(tempPercent)))
            val bCode = device.brightnessCode
            if (brightnessPercent != null && !bCode.isNullOrBlank()) {
                add(TuyaCommand(code = bCode, value = device.percentToRawBrightness(brightnessPercent)))
            }
        }
        return sendDeviceCommands(
            credentials = credentials,
            deviceId = device.id,
            commands = commands
        )
    }

    /**
     * Sets a Tuya light's color (and optional brightness/power). Supports Wi-Fi/Zigbee
     * bulbs (`colour_data_v2` / `colour_data`) as well as Tuya IR RGB lights via a
     * matching IR color key (e.g. `Blue`).
     */
    suspend fun setDeviceColor(
        credentials: TuyaCredentials,
        device: TuyaDevice,
        hue: Int,
        saturation: Int = 1000,
        brightnessPercent: Int? = null,
        colorName: String = "blue",
        turnOn: Boolean = true
    ): Boolean {
        if (device.usesInfraredApi) {
            val hubId = device.infraredHubId
                ?: throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Missing IR blaster hub ID",
                    endpoint = "/v2.0/infrareds/{infrared_id}/remotes/${device.id}/command",
                    message = "Cannot set color on ${device.name}: IR blaster hub not found."
                )
            val remoteInfo = device.irRemoteInfo ?: try {
                getInfraredRemoteKeys(credentials, hubId, device.id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            if (turnOn) {
                val powerKey = remoteInfo?.resolvePowerKey(true)
                sendInfraredCommand(
                    credentials = credentials,
                    infraredId = hubId,
                    remoteId = device.id,
                    categoryId = remoteInfo?.categoryId,
                    remoteIndex = remoteInfo?.remoteIndex,
                    irKey = powerKey,
                    fallbackKey = "Power"
                )
            }

            val colorKey = remoteInfo?.resolveColorKey(colorName)
            val fallback = colorName.replaceFirstChar { it.uppercaseChar() }
            return sendInfraredCommand(
                credentials = credentials,
                infraredId = hubId,
                remoteId = device.id,
                categoryId = remoteInfo?.categoryId,
                remoteIndex = remoteInfo?.remoteIndex,
                irKey = colorKey,
                fallbackKey = fallback
            )
        }

        val clampedHue = hue.coerceIn(0, 360)
        val clampedSat = saturation.coerceIn(0, 1000)
        val clampedBrightPct = (brightnessPercent ?: 100).coerceIn(1, 100)
        val switchCode = device.switchCode
        val colourCode = device.colourCode

        val commands = buildList {
            if (turnOn && !switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            if (colourCode != null) {
                if (device.hasWorkMode) {
                    add(TuyaCommand(code = "work_mode", value = "colour"))
                }
                if (colourCode == "colour_data_v2") {
                    val vRaw = (10 + ((clampedBrightPct - 1) * 990.0 / 99.0)).roundToInt().coerceIn(10, 1000)
                    val hsv = JSONObject()
                        .put("h", clampedHue)
                        .put("s", clampedSat)
                        .put("v", vRaw)
                    add(TuyaCommand(code = "colour_data_v2", value = hsv))
                } else {
                    val s255 = (clampedSat * 255.0 / 1000.0).roundToInt().coerceIn(0, 255)
                    val v255 = (25 + ((clampedBrightPct - 1) * 230.0 / 99.0)).roundToInt().coerceIn(25, 255)
                    val hsv = JSONObject()
                        .put("h", clampedHue)
                        .put("s", s255)
                        .put("v", v255)
                    add(TuyaCommand(code = "colour_data", value = hsv))
                }
            } else if (brightnessPercent != null && device.brightnessCode != null) {
                val bCode = device.brightnessCode!!
                add(TuyaCommand(code = bCode, value = device.percentToRawBrightness(clampedBrightPct)))
            }
        }

        if (commands.isEmpty()) {
            return if (turnOn) toggleDevicePower(credentials, device, turnOn = true) else false
        }
        return sendDeviceCommands(
            credentials = credentials,
            deviceId = device.id,
            commands = commands
        )
    }

    /**
     * Switches a Tuya light to Warm White (`work_mode = "white"`), setting warm colour temperature
     * when supported and preserving/applying brightness.
     */
    suspend fun setDeviceWarmWhite(
        credentials: TuyaCredentials,
        device: TuyaDevice,
        brightnessPercent: Int? = null,
        turnOn: Boolean = true,
    ): Boolean {
        val commands = buildList {
            val switchCode = device.switchCode
            if (turnOn && !switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            if (device.hasWorkMode) {
                add(TuyaCommand(code = "work_mode", value = "white"))
            }
            val tCode = device.tempCode
            if (!tCode.isNullOrBlank()) {
                add(TuyaCommand(code = tCode, value = device.percentToRawTemp(15)))
            }
            val bCode = device.brightnessCode
            if (brightnessPercent != null && !bCode.isNullOrBlank()) {
                add(TuyaCommand(code = bCode, value = device.percentToRawBrightness(brightnessPercent)))
            }
        }
        if (commands.isEmpty()) return false
        return sendDeviceCommands(credentials, device.id, commands)
    }

    /**
     * Switches a Tuya light into Music Mode (`work_mode = "music"`).
     */
    suspend fun setDeviceMusicMode(
        credentials: TuyaCredentials,
        device: TuyaDevice,
    ): Boolean {
        val commands = buildList {
            val switchCode = device.switchCode
            if (!switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            add(TuyaCommand(code = "work_mode", value = "music"))
        }
        return sendDeviceCommands(credentials, device.id, commands)
    }

    /**
     * Switches a Tuya light into a fast multi-colour rave scene (`work_mode = "scene"` + `scene_data_v2`),
     * falling back to plain `work_mode = "scene"` if `scene_data_v2` is rejected.
     */
    suspend fun setDeviceRaveSceneMode(
        credentials: TuyaCredentials,
        device: TuyaDevice,
    ): Boolean {
        val switchCode = device.switchCode
        if (device.sceneCode == "scene_data_v2") {
            val units = JSONArray()
            val raveHues = listOf(0, 120, 190, 285)
            raveHues.forEach { hue ->
                units.put(
                    JSONObject()
                        .put("unit_change_mode", "jump")
                        .put("unit_switch_duration", 35)
                        .put("unit_gradient_duration", 35)
                        .put("h", hue)
                        .put("s", 1000)
                        .put("v", 1000)
                        .put("bright", 0)
                        .put("temperature", 0)
                )
            }
            val scenePayload = JSONObject()
                .put("scene_num", 5)
                .put("scene_units", units)

            val fullCommands = buildList {
                if (!switchCode.isNullOrBlank()) {
                    add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
                }
                if (device.hasWorkMode) {
                    add(TuyaCommand(code = "work_mode", value = "scene"))
                }
                add(TuyaCommand(code = "scene_data_v2", value = scenePayload))
            }
            val ok = runCatching { sendDeviceCommands(credentials, device.id, fullCommands) }.isSuccess
            if (ok) return true
        }

        val simpleCommands = buildList {
            if (!switchCode.isNullOrBlank()) {
                add(TuyaCommand(code = switchCode, value = device.powerCommandValue(switchCode, true)))
            }
            add(TuyaCommand(code = "work_mode", value = "scene"))
        }
        return sendDeviceCommands(credentials, device.id, simpleCommands)
    }

    /**
     * Discovers Tuya Tap-to-Run scenes / automations across the user's Tuya homes.
     * Queries `GET /v1.0/homes/{home_id}/scenes` first and falls back to
     * `GET /v2.0/cloud/scene/rule?space_id={home_id}&type=tap_to_run` if v1.0
     * returns empty or is not enabled on the Tuya Cloud project.
     */
    suspend fun getUserScenes(credentials: TuyaCredentials): List<TuyaScene> {
        requireCredentials(credentials, requireUid = true)
        val homesRoot = executeAuthorizedRequest(
            method = "GET",
            path = "/v1.0/users/${credentials.userUid}/homes",
            credentials = credentials
        )
        val homesArray = extractArray(homesRoot.opt("result"), "list", "homes")
        val homeIds = buildList {
            for (i in 0 until homesArray.length()) {
                val obj = homesArray.optJSONObject(i) ?: continue
                val homeId = obj.optString("home_id")
                    .ifBlank { obj.optString("id") }
                    .trim()
                if (homeId.isNotEmpty() && homeId !in this) {
                    add(homeId)
                }
            }
        }
        if (homeIds.isEmpty()) return emptyList()

        val perHomeResults: List<Pair<List<TuyaScene>, Exception?>> = coroutineScope {
            homeIds.map { homeId ->
                async<Pair<List<TuyaScene>, Exception?>> {
                    var lastError: Exception? = null

                    // 1. Standard Smart Home Scene endpoint: GET /v1.0/homes/{home_id}/scenes
                    val v1Scenes = try {
                        val root = executeAuthorizedRequest(
                            method = "GET",
                            path = "/v1.0/homes/$homeId/scenes",
                            credentials = credentials
                        )
                        parseTuyaScenes(root.opt("result"), homeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        emptyList()
                    }
                    if (v1Scenes.isNotEmpty()) {
                        return@async v1Scenes to null
                    }

                    // 2. Fallback to Cloud Scene Linkage v2.0: GET /v2.0/cloud/scene/rule
                    val v2TapToRun = try {
                        val root = executeAuthorizedRequest(
                            method = "GET",
                            path = "/v2.0/cloud/scene/rule",
                            queryParams = mapOf(
                                "space_id" to homeId,
                                "type" to "tap_to_run",
                            ),
                            credentials = credentials
                        )
                        parseTuyaScenes(root.opt("result"), homeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (lastError == null) lastError = e
                        emptyList()
                    }
                    if (v2TapToRun.isNotEmpty()) {
                        return@async v2TapToRun to null
                    }

                    val v2All = try {
                        val root = executeAuthorizedRequest(
                            method = "GET",
                            path = "/v2.0/cloud/scene/rule",
                            queryParams = mapOf("space_id" to homeId),
                            credentials = credentials
                        )
                        parseTuyaScenes(root.opt("result"), homeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (lastError == null) lastError = e
                        emptyList()
                    }
                    if (v2All.isNotEmpty()) {
                        return@async v2All to null
                    }

                    emptyList<TuyaScene>() to lastError
                }
            }.awaitAll()
        }

        val combined = linkedMapOf<String, TuyaScene>()
        perHomeResults.forEach { (list, _) ->
            list.forEach { scene ->
                combined.putIfAbsent(scene.id, scene)
            }
        }
        if (combined.isEmpty()) {
            val firstError = perHomeResults.firstNotNullOfOrNull { it.second }
            if (firstError != null) {
                throw firstError
            }
        }
        return combined.values.toList()
    }

    private fun parseTuyaScenes(resultNode: Any?, homeId: String): List<TuyaScene> {
        val arr = extractArray(resultNode, "list", "scenes", "rules")
        return buildList {
            for (idx in 0 until arr.length()) {
                val item = arr.optJSONObject(idx) ?: continue
                val sceneId = item.optString("scene_id")
                    .ifBlank { item.optString("rule_id") }
                    .ifBlank { item.optString("id") }
                    .trim()
                val name = item.optString("name").trim()
                val itemHomeId = item.optString("home_id")
                    .ifBlank { item.optString("space_id") }
                    .trim()
                    .ifBlank { homeId }
                if (sceneId.isNotEmpty() && name.isNotEmpty()) {
                    add(TuyaScene(id = sceneId, homeId = itemHomeId, name = name))
                }
            }
        }
    }

    /**
     * Triggers a Tuya Tap-to-Run scene via `POST /v1.0/homes/{home_id}/scenes/{scene_id}/trigger`
     * (with fallback to `POST /v2.0/cloud/scene/rule/{scene_id}/actions/trigger` if needed).
     */
    suspend fun triggerScene(
        credentials: TuyaCredentials,
        homeId: String,
        sceneId: String
    ): Boolean {
        requireCredentials(credentials, requireUid = false)
        val cleanHomeId = homeId.trim()
        val cleanSceneId = sceneId.trim()
        if (cleanSceneId.isEmpty()) {
            throw IllegalArgumentException("Tuya Scene ID is required.")
        }

        if (cleanHomeId.isNotEmpty()) {
            val v1Path = "/v1.0/homes/$cleanHomeId/scenes/$cleanSceneId/trigger"
            try {
                val root = executeAuthorizedRequest(
                    method = "POST",
                    path = v1Path,
                    body = "{}",
                    credentials = credentials
                )
                verifyCommandResult(root, v1Path)
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (v1Error: TuyaApiException) {
                // Fall back to v2.0 scene rule trigger if the project uses Cloud Scene Linkage v2.0
                val v2Path = "/v2.0/cloud/scene/rule/$cleanSceneId/actions/trigger"
                try {
                    val root = executeAuthorizedRequest(
                        method = "POST",
                        path = v2Path,
                        body = "{}",
                        credentials = credentials
                    )
                    verifyCommandResult(root, v2Path)
                    return true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    throw v1Error
                }
            }
        }

        val v2Path = "/v2.0/cloud/scene/rule/$cleanSceneId/actions/trigger"
        val root = executeAuthorizedRequest(
            method = "POST",
            path = v2Path,
            body = "{}",
            credentials = credentials
        )
        verifyCommandResult(root, v2Path)
        return true
    }

    suspend fun testConnection(credentials: TuyaCredentials): TuyaConnectionTestResult {
        invalidateToken()
        getAccessToken(credentials, forceRefresh = true)
        val devices = getUserDevices(credentials, refreshStatuses = false, fetchFunctions = true)
        val lights = devices.filter { it.isControllableLight }
        val irLights = lights.count { it.usesInfraredApi || it.isIrLightDevice }
        return TuyaConnectionTestResult(
            deviceCount = devices.size,
            lightCount = lights.size,
            irLightCount = irLights
        )
    }

    private fun verifyCommandResult(root: JSONObject, endpoint: String) {
        val rawResult = root.opt("result")
        when (rawResult) {
            is Boolean -> {
                if (!rawResult) {
                    val code = if (root.has("code")) root.optInt("code") else null
                    val msg = root.optString("msg").ifBlank { "Tuya rejected command (result=false)" }
                    throw TuyaApiException(
                        code = code,
                        tuyaMessage = msg,
                        endpoint = endpoint,
                        message = "Tuya error ${code ?: "?"}: $msg ($endpoint)"
                    )
                }
            }
            is JSONObject -> {
                if (rawResult.has("success") && !rawResult.optBoolean("success", true)) {
                    val code = when {
                        rawResult.has("code") -> rawResult.optInt("code")
                        root.has("code") -> root.optInt("code")
                        else -> null
                    }
                    val msg = rawResult.optString("msg")
                        .ifBlank { root.optString("msg") }
                        .ifBlank { "Tuya rejected command (result.success=false)" }
                    throw TuyaApiException(
                        code = code,
                        tuyaMessage = msg,
                        endpoint = endpoint,
                        message = "Tuya error ${code ?: "?"}: $msg ($endpoint)"
                    )
                }
            }
        }
    }

    private suspend fun executeAuthorizedRequest(
        method: String,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
        body: String = "",
        credentials: TuyaCredentials
    ): JSONObject {
        val cleanCreds = credentials.trimmed()
        val token = getAccessToken(cleanCreds, forceRefresh = false)
        return try {
            executeSignedRequest(
                method = method,
                path = path,
                queryParams = queryParams,
                body = body,
                credentials = cleanCreds,
                accessToken = token
            )
        } catch (e: TuyaApiException) {
            if (e.code == TUYA_ERR_TOKEN_INVALID || e.code == TUYA_ERR_TOKEN_EXPIRED) {
                val freshToken = getAccessToken(cleanCreds, forceRefresh = true)
                executeSignedRequest(
                    method = method,
                    path = path,
                    queryParams = queryParams,
                    body = body,
                    credentials = cleanCreds,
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
        val cleanCreds = credentials.trimmed()
        val effectiveBase = resolveBaseUrl(cleanCreds).trimEnd('/')
        val upperMethod = method.uppercase(Locale.US)
        val canonicalPath = buildCanonicalUrl(path, queryParams)
        val fullUrl = "$effectiveBase$canonicalPath"
        val timestamp = System.currentTimeMillis().toString()
        val contentSha256 = sha256HexLower(body)
        val stringToSign = "$upperMethod\n$contentSha256\n\n$canonicalPath"
        val signPayload = buildString {
            append(cleanCreds.accessId)
            if (!accessToken.isNullOrEmpty()) {
                append(accessToken)
            }
            append(timestamp)
            append(stringToSign)
        }
        val sign = hmacSha256HexUpper(signPayload, cleanCreds.accessSecret)

        val requestBuilder = Request.Builder()
            .url(fullUrl)
            .header("client_id", cleanCreds.accessId)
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
                endpoint = fullUrl,
                message = "Network error calling $fullUrl: ${e.message ?: "connection failed"}",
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
                    endpoint = fullUrl,
                    message = "$detail ($fullUrl)"
                )
            }

            if (json == null) {
                throw TuyaApiException(
                    code = null,
                    tuyaMessage = "Invalid JSON response",
                    endpoint = fullUrl,
                    message = "Unexpected non-JSON response from $fullUrl: ${rawBody.take(160)}"
                )
            }

            if (!json.optBoolean("success", false)) {
                val code = if (json.has("code")) json.optInt("code") else null
                val msg = json.optString("msg").ifBlank { "Unknown Tuya error" }
                throw TuyaApiException(
                    code = code,
                    tuyaMessage = msg,
                    endpoint = fullUrl,
                    message = "Tuya error ${code ?: "?"}: $msg ($fullUrl)"
                )
            }

            json
        }
    }

    private fun requireCredentials(credentials: TuyaCredentials, requireUid: Boolean) {
        val cleanCreds = credentials.trimmed()
        if (cleanCreds.accessId.isBlank() || cleanCreds.accessSecret.isBlank()) {
            throw TuyaApiException(
                code = null,
                tuyaMessage = "Missing Tuya Access ID or Access Secret",
                endpoint = fullEndpointUrl("config", cleanCreds),
                message = "Configure Tuya Access ID and Access Secret in ⚙ Settings first."
            )
        }
        if (requireUid && cleanCreds.userUid.isBlank()) {
            throw TuyaApiException(
                code = null,
                tuyaMessage = "Missing Tuya User UID",
                endpoint = fullEndpointUrl("config", cleanCreds),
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

    private fun parseFunctionsArray(array: JSONArray?): List<TuyaDeviceFunction> {
        if (array == null) return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val code = item.optString("code").trim()
                if (code.isNotEmpty()) {
                    add(
                        TuyaDeviceFunction(
                            code = code,
                            type = item.optString("type").trim(),
                            values = item.optString("values").trim()
                        )
                    )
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
