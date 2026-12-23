package com.example.aibutlerbrian.v2

import com.example.aibutlerbrian.tuya.TuyaDevice

/**
 * Pure health classification helpers for V2 top-bar live status dots (TCL & Tuya).
 */
internal object V2HealthClassifier {
    fun classifyTclProbe(probeResult: Result<String>, endpoint: String): Pair<HealthStatus, String> =
        probeResult.fold(
            onSuccess = { msg -> HealthStatus.ONLINE to msg },
            onFailure = { err ->
                val raw = err.message.orEmpty()
                if (raw.contains("Allow ADB", ignoreCase = true) ||
                    raw.contains("authorization", ignoreCase = true)
                ) {
                    HealthStatus.DEGRADED to "Approve ADB on TCL ($endpoint)"
                } else {
                    HealthStatus.OFFLINE to "Offline ($endpoint)"
                }
            },
        )

    fun classifyTuyaState(
        isConfigured: Boolean,
        smartBulbs: List<TuyaDevice>,
        lastError: String?,
    ): Pair<HealthStatus, String> {
        if (!isConfigured) {
            return HealthStatus.OFFLINE to "Not configured"
        }
        if (!lastError.isNullOrBlank()) {
            return HealthStatus.OFFLINE to lastError
        }
        if (smartBulbs.isEmpty()) {
            return HealthStatus.DEGRADED to "Connected • 0 bulbs"
        }
        val onlineCount = smartBulbs.count { it.online }
        return when {
            onlineCount == smartBulbs.size -> HealthStatus.ONLINE to "$onlineCount/${smartBulbs.size} bulbs online"
            onlineCount > 0 -> HealthStatus.DEGRADED to "$onlineCount/${smartBulbs.size} bulbs online"
            else -> HealthStatus.OFFLINE to "0/${smartBulbs.size} bulbs online"
        }
    }
}
